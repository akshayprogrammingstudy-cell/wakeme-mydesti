import base64
import hashlib
import hmac
import json
import math
import os
import re
import secrets
import time
import urllib.parse
from contextlib import asynccontextmanager
from datetime import datetime, timezone
from pathlib import Path
from typing import Any, Optional

import httpx
from bson import ObjectId
from dotenv import load_dotenv
from fastapi import Depends, FastAPI, File, Header, HTTPException, Query, UploadFile
from fastapi.middleware.cors import CORSMiddleware
from fastapi.responses import FileResponse, JSONResponse
from fastapi.staticfiles import StaticFiles
from pydantic import BaseModel, Field
from pymongo import ASCENDING, DESCENDING, MongoClient
from pymongo.errors import DuplicateKeyError, PyMongoError

BASE_DIR = Path(__file__).resolve().parent
FRONTEND_DIR = BASE_DIR.parent / "frontend"
UPLOADS_DIR = BASE_DIR / "uploads"
UPLOADS_DIR.mkdir(parents=True, exist_ok=True)

load_dotenv(BASE_DIR / ".env")

MONGODB_URI = os.getenv("MONGODB_URI", "").strip()
DB_NAME = os.getenv("DB_NAME", "wakeme").strip() or "wakeme"
JWT_SECRET = os.getenv("JWT_SECRET", "").strip() or secrets.token_urlsafe(32)
JAVA_GEO_ENGINE_URL = os.getenv("JAVA_GEO_ENGINE_URL", "http://127.0.0.1:8085").rstrip("/")
SPOTIFY_CLIENT_ID = os.getenv("SPOTIFY_CLIENT_ID", "").strip()
SPOTIFY_CLIENT_SECRET = os.getenv("SPOTIFY_CLIENT_SECRET", "").strip()
TOKEN_TTL_SECONDS = 60 * 60 * 24 * 14  # 14 days
ALLOWED_AUDIO_EXTENSIONS = {".mp3", ".wav", ".ogg", ".m4a", ".aac", ".flac", ".webm"}

mongo_client: Optional[MongoClient] = None
db = None
spotify_token_cache: dict[str, Any] = {"token": None, "expires_at": 0.0}


def get_db():
    global mongo_client, db
    if db is not None:
        return db
    if not MONGODB_URI:
        raise HTTPException(
            status_code=503,
            detail="MONGODB_URI is not configured. Add it to wakeme-v2/backend/.env",
        )
    try:
        mongo_client = MongoClient(MONGODB_URI, serverSelectionTimeoutMS=6000)
        mongo_client.admin.command("ping")
        database = mongo_client[DB_NAME]
        database.users.create_index([("email", ASCENDING)], unique=True)
        database.saved_addresses.create_index([("user_id", ASCENDING), ("created_at", DESCENDING)])
        database.audio_files.create_index([("user_id", ASCENDING), ("created_at", DESCENDING)])
        db = database
        return db
    except Exception as exc:
        raise HTTPException(status_code=503, detail=f"MongoDB connection failed: {exc}")


@asynccontextmanager
async def lifespan(_: FastAPI):
    try:
        get_db()
    except Exception as exc:
        print(f"[WakeMe] Warning: MongoDB not ready at startup: {exc}")
    yield
    if mongo_client is not None:
        mongo_client.close()


app = FastAPI(title="WakeMe v2 API", version="2.0.0", lifespan=lifespan)

app.add_middleware(
    CORSMiddleware,
    allow_origins=["*"],
    allow_credentials=True,
    allow_methods=["*"],
    allow_headers=["*"],
)


# ---------------------------------------------------------------------------
# Security helpers (stdlib scrypt + HMAC-SHA256 bearer token)
# ---------------------------------------------------------------------------
def hash_password(password: str) -> str:
    salt = secrets.token_hex(16)
    digest = hashlib.scrypt(password.encode("utf-8"), salt=salt.encode("utf-8"), n=16384, r=8, p=1)
    return f"scrypt${salt}${digest.hex()}"


def verify_password(password: str, stored: str) -> bool:
    try:
        scheme, salt, hex_digest = stored.split("$", 2)
        if scheme != "scrypt":
            return False
        candidate = hashlib.scrypt(password.encode("utf-8"), salt=salt.encode("utf-8"), n=16384, r=8, p=1)
        return hmac.compare_digest(candidate.hex(), hex_digest)
    except Exception:
        return False


def _b64url(data: bytes) -> str:
    return base64.urlsafe_b64encode(data).rstrip(b"=").decode("ascii")


def _b64url_decode(data: str) -> bytes:
    padding = "=" * (-len(data) % 4)
    return base64.urlsafe_b64decode(data + padding)


def create_token(user_id: str, email: str) -> str:
    header = _b64url(json.dumps({"alg": "HS256", "typ": "JWT"}, separators=(",", ":")).encode("utf-8"))
    payload = _b64url(
        json.dumps(
            {"sub": user_id, "email": email, "exp": int(time.time()) + TOKEN_TTL_SECONDS},
            separators=(",", ":"),
        ).encode("utf-8")
    )
    signing_input = f"{header}.{payload}".encode("ascii")
    sig = _b64url(hmac.new(JWT_SECRET.encode("utf-8"), signing_input, hashlib.sha256).digest())
    return f"{header}.{payload}.{sig}"


def decode_token(token: str) -> dict[str, Any]:
    parts = token.split(".")
    if len(parts) != 3:
        raise HTTPException(status_code=401, detail="Invalid session token")
    header, payload, sig = parts
    expected = _b64url(
        hmac.new(JWT_SECRET.encode("utf-8"), f"{header}.{payload}".encode("ascii"), hashlib.sha256).digest()
    )
    if not hmac.compare_digest(sig, expected):
        raise HTTPException(status_code=401, detail="Invalid session signature")
    data = json.loads(_b64url_decode(payload).decode("utf-8"))
    if int(data.get("exp", 0)) < int(time.time()):
        raise HTTPException(status_code=401, detail="Session expired. Please sign in again.")
    return data


def get_current_user(authorization: Optional[str] = Header(default=None)) -> dict[str, Any]:
    if not authorization or not authorization.lower().startswith("bearer "):
        raise HTTPException(status_code=401, detail="Please sign in first")
    token = authorization.split(" ", 1)[1].strip()
    claims = decode_token(token)
    database = get_db()
    try:
        oid = ObjectId(claims["sub"])
    except Exception:
        raise HTTPException(status_code=401, detail="Invalid user identifier")
    user = database.users.find_one({"_id": oid})
    if not user:
        raise HTTPException(status_code=401, detail="Account not found")
    return {"id": str(user["_id"]), "email": user["email"], "name": user.get("name", user["email"])}


def serialize_address(doc: dict[str, Any]) -> dict[str, Any]:
    return {
        "id": str(doc["_id"]),
        "name": doc.get("name", ""),
        "address": doc.get("address", ""),
        "latitude": float(doc["latitude"]),
        "longitude": float(doc["longitude"]),
        "radiusMeters": int(doc.get("radius_meters", 500)),
        "transportMode": doc.get("transport_mode", "BUS"),
        "audioType": doc.get("audio_type", "default"),
        "audioFileId": doc.get("audio_file_id"),
        "audioFileName": doc.get("audio_file_name"),
        "spotifyTrackName": doc.get("spotify_track_name"),
        "spotifyUrl": doc.get("spotify_url"),
        "isArmed": bool(doc.get("is_armed", True)),
        "createdAt": doc.get("created_at"),
        "updatedAt": doc.get("updated_at"),
    }


def serialize_audio(doc: dict[str, Any]) -> dict[str, Any]:
    file_id = str(doc["_id"])
    return {
        "id": file_id,
        "originalName": doc.get("original_name", "audio"),
        "contentType": doc.get("content_type", "audio/mpeg"),
        "sizeBytes": int(doc.get("size_bytes", 0)),
        "streamUrl": f"/api/audio/{file_id}",
        "createdAt": doc.get("created_at"),
    }


# ---------------------------------------------------------------------------
# Request models
# ---------------------------------------------------------------------------
class RegisterRequest(BaseModel):
    name: str = Field(min_length=1, max_length=80)
    email: str = Field(min_length=4, max_length=160)
    password: str = Field(min_length=6, max_length=128)


class LoginRequest(BaseModel):
    email: str = Field(min_length=4, max_length=160)
    password: str = Field(min_length=1, max_length=128)


class AddressPayload(BaseModel):
    name: str = Field(min_length=1, max_length=120)
    address: str = Field(default="", max_length=400)
    latitude: float = Field(ge=-90.0, le=90.0)
    longitude: float = Field(ge=-180.0, le=180.0)
    radiusMeters: int = Field(default=500, ge=50, le=25000)
    transportMode: str = Field(default="BUS")
    audioType: str = Field(default="default")
    audioFileId: Optional[str] = None
    audioFileName: Optional[str] = None
    spotifyTrackName: Optional[str] = None
    spotifyUrl: Optional[str] = None
    isArmed: bool = True


class ArmTogglePayload(BaseModel):
    isArmed: bool


class GeoCheckPayload(BaseModel):
    id: str = ""
    userLat: float = Field(ge=-90.0, le=90.0)
    userLon: float = Field(ge=-180.0, le=180.0)
    accuracyMeters: float = 25.0
    targetLat: float = Field(ge=-90.0, le=90.0)
    targetLon: float = Field(ge=-180.0, le=180.0)
    radiusMeters: float = 500.0
    transportMode: str = "BUS"


class GeoBatchTarget(BaseModel):
    id: str
    targetLat: float
    targetLon: float
    radiusMeters: float = 500.0
    transportMode: str = "BUS"


class GeoBatchPayload(BaseModel):
    userLat: float = Field(ge=-90.0, le=90.0)
    userLon: float = Field(ge=-180.0, le=180.0)
    accuracyMeters: float = 25.0
    targets: list[GeoBatchTarget] = []


# ---------------------------------------------------------------------------
# Health & status
# ---------------------------------------------------------------------------
@app.get("/api/health")
async def health():
    mongo_ok = False
    mongo_error = None
    try:
        database = get_db()
        database.command("ping")
        mongo_ok = True
    except Exception as exc:
        mongo_error = str(exc)

    java_ok = False
    java_info = None
    try:
        async with httpx.AsyncClient(timeout=1.5) as client:
            res = await client.get(f"{JAVA_GEO_ENGINE_URL}/api/geo/health")
            if res.status_code == 200:
                java_ok = True
                java_info = res.json()
    except Exception:
        java_ok = False

    return {
        "status": "ok" if mongo_ok else "degraded",
        "backend": "python-fastapi",
        "mongodb": {"connected": mongo_ok, "database": DB_NAME, "error": mongo_error},
        "javaGeoEngine": {"connected": java_ok, "info": java_info},
        "spotifyApiConfigured": bool(SPOTIFY_CLIENT_ID and SPOTIFY_CLIENT_SECRET),
    }


# ---------------------------------------------------------------------------
# Auth routes (stored in MongoDB users collection)
# ---------------------------------------------------------------------------
@app.post("/api/auth/register")
def register(payload: RegisterRequest):
    database = get_db()
    email = payload.email.strip().lower()
    if "@" not in email or "." not in email.split("@")[-1]:
        raise HTTPException(status_code=400, detail="Enter a valid email address")
    now = datetime.now(timezone.utc).isoformat()
    user_doc = {
        "name": payload.name.strip(),
        "email": email,
        "password_hash": hash_password(payload.password),
        "created_at": now,
    }
    try:
        inserted = database.users.insert_one(user_doc)
    except DuplicateKeyError:
        raise HTTPException(status_code=409, detail="An account with this email already exists")
    except PyMongoError as exc:
        raise HTTPException(status_code=500, detail=f"Database error: {exc}")

    user_id = str(inserted.inserted_id)
    token = create_token(user_id, email)
    return {
        "token": token,
        "user": {"id": user_id, "name": user_doc["name"], "email": email},
    }


@app.post("/api/auth/login")
def login(payload: LoginRequest):
    database = get_db()
    email = payload.email.strip().lower()
    user = database.users.find_one({"email": email})
    if not user or not verify_password(payload.password, user.get("password_hash", "")):
        raise HTTPException(status_code=401, detail="Invalid email or password")
    user_id = str(user["_id"])
    token = create_token(user_id, email)
    return {
        "token": token,
        "user": {"id": user_id, "name": user.get("name", email), "email": email},
    }


@app.get("/api/auth/me")
def me(user: dict[str, Any] = Depends(get_current_user)):
    return {"user": user}


# ---------------------------------------------------------------------------
# Saved addresses CRUD (MongoDB saved_addresses collection)
# ---------------------------------------------------------------------------
@app.get("/api/addresses")
def list_addresses(user: dict[str, Any] = Depends(get_current_user)):
    database = get_db()
    docs = database.saved_addresses.find({"user_id": user["id"]}).sort("created_at", DESCENDING)
    return {"addresses": [serialize_address(d) for d in docs]}


@app.post("/api/addresses", status_code=201)
def create_address(payload: AddressPayload, user: dict[str, Any] = Depends(get_current_user)):
    database = get_db()
    now = datetime.now(timezone.utc).isoformat()
    doc = {
        "user_id": user["id"],
        "name": payload.name.strip(),
        "address": payload.address.strip(),
        "latitude": float(payload.latitude),
        "longitude": float(payload.longitude),
        "radius_meters": int(payload.radiusMeters),
        "transport_mode": payload.transportMode.upper(),
        "audio_type": payload.audioType,
        "audio_file_id": payload.audioFileId,
        "audio_file_name": payload.audioFileName,
        "spotify_track_name": payload.spotifyTrackName,
        "spotify_url": payload.spotifyUrl,
        "is_armed": bool(payload.isArmed),
        "created_at": now,
        "updated_at": now,
    }
    res = database.saved_addresses.insert_one(doc)
    doc["_id"] = res.inserted_id
    return {"address": serialize_address(doc)}


@app.put("/api/addresses/{address_id}")
def update_address(address_id: str, payload: AddressPayload, user: dict[str, Any] = Depends(get_current_user)):
    database = get_db()
    try:
        oid = ObjectId(address_id)
    except Exception:
        raise HTTPException(status_code=400, detail="Invalid address ID")
    now = datetime.now(timezone.utc).isoformat()
    updates = {
        "name": payload.name.strip(),
        "address": payload.address.strip(),
        "latitude": float(payload.latitude),
        "longitude": float(payload.longitude),
        "radius_meters": int(payload.radiusMeters),
        "transport_mode": payload.transportMode.upper(),
        "audio_type": payload.audioType,
        "audio_file_id": payload.audioFileId,
        "audio_file_name": payload.audioFileName,
        "spotify_track_name": payload.spotifyTrackName,
        "spotify_url": payload.spotifyUrl,
        "is_armed": bool(payload.isArmed),
        "updated_at": now,
    }
    res = database.saved_addresses.update_one({"_id": oid, "user_id": user["id"]}, {"$set": updates})
    if res.matched_count == 0:
        raise HTTPException(status_code=404, detail="Saved address not found")
    updated = database.saved_addresses.find_one({"_id": oid})
    return {"address": serialize_address(updated)}


@app.patch("/api/addresses/{address_id}/arm")
def toggle_arm(address_id: str, payload: ArmTogglePayload, user: dict[str, Any] = Depends(get_current_user)):
    database = get_db()
    try:
        oid = ObjectId(address_id)
    except Exception:
        raise HTTPException(status_code=400, detail="Invalid address ID")
    res = database.saved_addresses.update_one(
        {"_id": oid, "user_id": user["id"]},
        {"$set": {"is_armed": bool(payload.isArmed), "updated_at": datetime.now(timezone.utc).isoformat()}},
    )
    if res.matched_count == 0:
        raise HTTPException(status_code=404, detail="Saved address not found")
    updated = database.saved_addresses.find_one({"_id": oid})
    return {"address": serialize_address(updated)}


@app.delete("/api/addresses/{address_id}")
def delete_address(address_id: str, user: dict[str, Any] = Depends(get_current_user)):
    database = get_db()
    try:
        oid = ObjectId(address_id)
    except Exception:
        raise HTTPException(status_code=400, detail="Invalid address ID")
    res = database.saved_addresses.delete_one({"_id": oid, "user_id": user["id"]})
    if res.deleted_count == 0:
        raise HTTPException(status_code=404, detail="Saved address not found")
    return {"deleted": True, "id": address_id}


# ---------------------------------------------------------------------------
# Place search autocomplete & reverse geocoding (Photon + Nominatim fallback)
# ---------------------------------------------------------------------------
@app.get("/api/places/search")
async def search_places(q: str = Query(min_length=2, max_length=200), limit: int = Query(default=6, ge=1, le=10)):
    query = q.strip()
    headers = {"User-Agent": "WakeMeV2/2.0 (com.wakeme.app)", "Accept": "application/json"}
    suggestions: list[dict[str, Any]] = []

    async with httpx.AsyncClient(timeout=6.0, headers=headers) as client:
        # 1) Photon (fast OpenStreetMap fuzzy autocomplete)
        try:
            r = await client.get("https://photon.komoot.io/api/", params={"q": query, "limit": limit})
            if r.status_code == 200:
                features = r.json().get("features", [])
                seen = set()
                for feat in features:
                    coords = (feat.get("geometry") or {}).get("coordinates") or []
                    if len(coords) < 2:
                        continue
                    lon, lat = float(coords[0]), float(coords[1])
                    props = feat.get("properties") or {}
                    title = props.get("name") or props.get("street") or props.get("city") or ""
                    sub_parts = [
                        p for p in [props.get("street"), props.get("city"), props.get("state"), props.get("country")]
                        if p and p != title
                    ]
                    subtitle = ", ".join(dict.fromkeys(sub_parts))
                    label = f"{title}, {subtitle}".strip(", ") if title else subtitle
                    if not label or label in seen:
                        continue
                    seen.add(label)
                    suggestions.append(
                        {"title": title or label, "subtitle": subtitle, "label": label, "lat": lat, "lon": lon, "source": "photon"}
                    )
        except Exception:
            pass

        # 2) Fallback to Nominatim if Photon returned nothing
        if not suggestions:
            try:
                r = await client.get(
                    "https://nominatim.openstreetmap.org/search",
                    params={"q": query, "format": "json", "limit": limit, "addressdetails": 0},
                )
                if r.status_code == 200:
                    seen = set()
                    for item in r.json():
                        label = str(item.get("display_name", "")).strip()
                        if not label or label in seen:
                            continue
                        seen.add(label)
                        parts = [p.strip() for p in label.split(",") if p.strip()]
                        title = parts[0] if parts else label
                        subtitle = ", ".join(parts[1:4])
                        suggestions.append(
                            {
                                "title": title,
                                "subtitle": subtitle,
                                "label": label,
                                "lat": float(item["lat"]),
                                "lon": float(item["lon"]),
                                "source": "nominatim",
                            }
                        )
            except Exception:
                pass

    return {"query": query, "suggestions": suggestions[:limit]}


@app.get("/api/places/reverse")
async def reverse_geocode(lat: float = Query(ge=-90, le=90), lon: float = Query(ge=-180, le=180)):
    headers = {"User-Agent": "WakeMeV2/2.0 (com.wakeme.app)", "Accept": "application/json"}
    async with httpx.AsyncClient(timeout=5.0, headers=headers) as client:
        try:
            r = await client.get(
                "https://nominatim.openstreetmap.org/reverse",
                params={"lat": lat, "lon": lon, "format": "json"},
            )
            if r.status_code == 200:
                data = r.json()
                display = data.get("display_name") or f"{lat:.5f}, {lon:.5f}"
                name = data.get("name") or display.split(",")[0].strip()
                return {"name": name, "address": display, "lat": lat, "lon": lon}
        except Exception:
            pass
    return {"name": "Selected Spot", "address": f"{lat:.5f}, {lon:.5f}", "lat": lat, "lon": lon}


# ---------------------------------------------------------------------------
# Folder audio upload & streaming (MongoDB metadata + uploads directory)
# ---------------------------------------------------------------------------
@app.post("/api/audio/upload", status_code=201)
async def upload_audio(file: UploadFile = File(...), user: dict[str, Any] = Depends(get_current_user)):
    original_name = Path(file.filename or "alarm.mp3").name
    ext = Path(original_name).suffix.lower()
    if ext not in ALLOWED_AUDIO_EXTENSIONS:
        raise HTTPException(
            status_code=400,
            detail=f"Unsupported audio format '{ext}'. Use MP3, WAV, OGG, M4A, AAC, FLAC, or WEBM.",
        )

    content = await file.read()
    max_bytes = 25 * 1024 * 1024
    if not content:
        raise HTTPException(status_code=400, detail="Uploaded file is empty")
    if len(content) > max_bytes:
        raise HTTPException(status_code=413, detail="Audio file exceeds 25 MB limit")

    safe_disk_name = f"{secrets.token_hex(12)}{ext}"
    disk_path = UPLOADS_DIR / safe_disk_name
    disk_path.write_bytes(content)

    database = get_db()
    doc = {
        "user_id": user["id"],
        "original_name": original_name,
        "disk_name": safe_disk_name,
        "content_type": file.content_type or "audio/mpeg",
        "size_bytes": len(content),
        "created_at": datetime.now(timezone.utc).isoformat(),
    }
    res = database.audio_files.insert_one(doc)
    doc["_id"] = res.inserted_id
    return {"audio": serialize_audio(doc)}


@app.get("/api/audio")
def list_audio(user: dict[str, Any] = Depends(get_current_user)):
    database = get_db()
    docs = database.audio_files.find({"user_id": user["id"]}).sort("created_at", DESCENDING)
    return {"files": [serialize_audio(d) for d in docs]}


@app.get("/api/audio/{file_id}")
def stream_audio(file_id: str):
    database = get_db()
    try:
        oid = ObjectId(file_id)
    except Exception:
        raise HTTPException(status_code=400, detail="Invalid audio ID")
    doc = database.audio_files.find_one({"_id": oid})
    if not doc:
        raise HTTPException(status_code=404, detail="Audio file not found")
    disk_path = UPLOADS_DIR / doc["disk_name"]
    if not disk_path.exists():
        raise HTTPException(status_code=404, detail="Audio file missing on disk")
    return FileResponse(disk_path, media_type=doc.get("content_type", "audio/mpeg"), filename=doc.get("original_name"))


@app.delete("/api/audio/{file_id}")
def delete_audio(file_id: str, user: dict[str, Any] = Depends(get_current_user)):
    database = get_db()
    try:
        oid = ObjectId(file_id)
    except Exception:
        raise HTTPException(status_code=400, detail="Invalid audio ID")
    doc = database.audio_files.find_one({"_id": oid, "user_id": user["id"]})
    if not doc:
        raise HTTPException(status_code=404, detail="Audio file not found")
    disk_path = UPLOADS_DIR / doc["disk_name"]
    if disk_path.exists():
        disk_path.unlink(missing_ok=True)
    database.audio_files.delete_one({"_id": oid})
    return {"deleted": True, "id": file_id}


# ---------------------------------------------------------------------------
# Spotify helper (uses Spotify Web API if keys configured, else search helper)
# ---------------------------------------------------------------------------
async def get_spotify_app_token() -> Optional[str]:
    if not SPOTIFY_CLIENT_ID or not SPOTIFY_CLIENT_SECRET:
        return None
    if spotify_token_cache["token"] and time.time() < spotify_token_cache["expires_at"]:
        return spotify_token_cache["token"]
    try:
        creds = base64.b64encode(f"{SPOTIFY_CLIENT_ID}:{SPOTIFY_CLIENT_SECRET}".encode("utf-8")).decode("ascii")
        async with httpx.AsyncClient(timeout=5.0) as client:
            res = await client.post(
                "https://accounts.spotify.com/api/token",
                data={"grant_type": "client_credentials"},
                headers={"Authorization": f"Basic {creds}"},
            )
            if res.status_code == 200:
                payload = res.json()
                spotify_token_cache["token"] = payload["access_token"]
                spotify_token_cache["expires_at"] = time.time() + int(payload.get("expires_in", 3600)) - 60
                return spotify_token_cache["token"]
    except Exception:
        pass
    return None


@app.get("/api/spotify/search")
async def spotify_search(q: str = Query(min_length=1, max_length=150)):
    query = q.strip()
    token = await get_spotify_app_token()
    if token:
        try:
            async with httpx.AsyncClient(timeout=5.0) as client:
                res = await client.get(
                    "https://api.spotify.com/v1/search",
                    params={"q": query, "type": "track", "limit": 6},
                    headers={"Authorization": f"Bearer {token}"},
                )
                if res.status_code == 200:
                    tracks = []
                    for item in (res.json().get("tracks") or {}).get("items", []):
                        artists = ", ".join(a.get("name", "") for a in item.get("artists", []))
                        tracks.append(
                            {
                                "name": item.get("name", query),
                                "artist": artists,
                                "label": f"{item.get('name', query)} — {artists}".strip(" —"),
                                "spotifyUrl": (item.get("external_urls") or {}).get("spotify"),
                                "previewUrl": item.get("preview_url"),
                            }
                        )
                    return {"configured": True, "tracks": tracks}
        except Exception:
            pass

    # Clean fallback link so user can still pick/save any song name and open in Spotify
    encoded = urllib.parse.quote(query)
    return {
        "configured": False,
        "tracks": [
            {
                "name": query,
                "artist": "Open in Spotify search",
                "label": query,
                "spotifyUrl": f"https://open.spotify.com/search/{encoded}",
                "previewUrl": None,
            }
        ],
    }


# ---------------------------------------------------------------------------
# Java 17 GeoWakeEngine proxy with Python fallback
# ---------------------------------------------------------------------------
def _python_geo_eval(user_lat: float, user_lon: float, acc: float, t_lat: float, t_lon: float, radius: float, mode: str, tid: str = "") -> dict[str, Any]:
    r_earth = 6_371_000.0
    d_lat = math.radians(t_lat - user_lat)
    d_lon = math.radians(t_lon - user_lon)
    a = (
        math.sin(d_lat / 2) ** 2
        + math.cos(math.radians(user_lat)) * math.cos(math.radians(t_lat)) * math.sin(d_lon / 2) ** 2
    )
    distance = r_earth * 2 * math.atan2(math.sqrt(a), math.sqrt(max(0.0, 1.0 - a)))
    speeds = {"WALKING": 1.4, "CYCLING": 4.5, "BUS": 8.5, "CAR": 13.5, "TRAIN": 20.0}
    speed = speeds.get((mode or "BUS").upper(), 8.0)
    safe_r = max(50.0, min(25000.0, radius))
    eta = int(round(max(0.0, distance - safe_r) / speed))
    accurate = acc > 0 and acc <= max(safe_r * 1.2, 250.0)
    inside = distance <= safe_r
    should_wake = inside and accurate
    if should_wake:
        status = "INSIDE_RADIUS"
    elif inside:
        status = "POOR_ACCURACY"
    elif distance <= safe_r * 2.5:
        status = "APPROACHING"
    else:
        status = "FAR"
    return {
        "id": tid,
        "distanceMeters": round(distance, 2),
        "radiusMeters": safe_r,
        "accuracyMeters": acc,
        "etaSeconds": eta,
        "pollingIntervalMs": 2000 if distance <= safe_r * 2.5 else 3500,
        "status": status,
        "shouldWake": should_wake,
        "engine": "python-fallback",
    }


@app.post("/api/geo/check")
async def geo_check(payload: GeoCheckPayload):
    try:
        async with httpx.AsyncClient(timeout=1.5) as client:
            res = await client.post(f"{JAVA_GEO_ENGINE_URL}/api/geo/check", json=payload.model_dump())
            if res.status_code == 200:
                return res.json()
    except Exception:
        pass
    return _python_geo_eval(
        payload.userLat, payload.userLon, payload.accuracyMeters,
        payload.targetLat, payload.targetLon, payload.radiusMeters, payload.transportMode, payload.id,
    )


@app.post("/api/geo/batch")
async def geo_batch(payload: GeoBatchPayload):
    try:
        async with httpx.AsyncClient(timeout=1.5) as client:
            res = await client.post(f"{JAVA_GEO_ENGINE_URL}/api/geo/batch", json=payload.model_dump())
            if res.status_code == 200:
                return res.json()
    except Exception:
        pass
    results = [
        _python_geo_eval(
            payload.userLat, payload.userLon, payload.accuracyMeters,
            t.targetLat, t.targetLon, t.radiusMeters, t.transportMode, t.id,
        )
        for t in payload.targets
    ]
    nearest = min(results, key=lambda x: x["distanceMeters"], default=None)
    return {
        "engine": "python-fallback",
        "results": results,
        "nearestId": nearest["id"] if nearest else "",
        "nearestDistanceMeters": nearest["distanceMeters"] if nearest else None,
        "anyTriggered": any(r["shouldWake"] for r in results),
    }


# ---------------------------------------------------------------------------
# Frontend static hosting
# ---------------------------------------------------------------------------
if FRONTEND_DIR.exists():
    app.mount("/static", StaticFiles(directory=str(FRONTEND_DIR)), name="static")

    @app.get("/")
    def index():
        return FileResponse(str(FRONTEND_DIR / "index.html"))
else:
    @app.get("/")
    def index_missing():
        return JSONResponse({"message": "WakeMe v2 API running. Frontend folder not found."})


if __name__ == "__main__":
    import uvicorn

    port = int(os.getenv("PORT", "8000"))
    uvicorn.run("main:app", host="0.0.0.0", port=port, reload=False)
