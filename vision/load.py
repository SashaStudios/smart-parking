# plate_parking_fastapi.py
# ---------------------------------------------------------------
#  • фиксируем номера автомобилей с камеры (YOLO + EasyOCR)
#  • НЕ пишем напрямую в SQLite, а ходим по HTTP к FastAPI
# ---------------------------------------------------------------

from ultralytics import YOLO
import easyocr, cv2, time, re, requests
from collections import defaultdict
from PIL import ImageFont, ImageDraw, Image

# ═══════════════════════════════  БАЗОВЫЕ ДАННЫЕ  ══════════════════════════════
API_URL  = "http://127.0.0.1:8000"     # FastAPI на локальном ПК
PARK_ID  = "0001"
ADDRESS  = "Учебная парковка"         # не используется в скрипте, но хранится в БД
CAPACITY = 5                            # вместимость парковки

# ═══════════════════════════════  HTTP-функции  ═══════════════════════════════
def db_get_plates() -> list[str]:
    try:
        resp = requests.get(f"{API_URL}/parkings/{PARK_ID}", timeout=3)
        resp.raise_for_status()
        data = resp.json()
        return data.get("plates", [])
    except Exception as e:
        print("[db_get_plates] HTTP error:", e)
        return []

def db_set_plates(lst: list[str]):
    payload = {"parking_id": PARK_ID, "plates": lst}
    try:
        resp = requests.post(f"{API_URL}/parkings/update", json=payload, timeout=3)
        resp.raise_for_status()
    except Exception as e:
        print("[db_set_plates] HTTP error:", e)

# Инициализируем кэш текущих номеров:
plates_cache = db_get_plates()

# ═══════════════════════════════  YOLO + OCR  ══════════════════════════════════
import os

WEIGHTS = os.environ.get("PLATE_WEIGHTS", "best.pt")
detector = YOLO(WEIGHTS)
ocr      = easyocr.Reader(['ru', 'en'], gpu=True)
FONT = ImageFont.truetype(os.environ.get("OCR_FONT", "DejaVuSans.ttf"), 24)
LAT2CYR  = str.maketrans("ABEKMHOPCTX", "АВЕКМНОРСТХ")
DIG2LET  = {"8":"В","6":"Б","5":"С","3":"З","0":"О","1":"Т"}
LET2DIG  = {v: k for k, v in DIG2LET.items()}
TPL      = "LDDDLLRRR"
KEEP     = re.compile(r"[А-Я0-9]")
PLATE_RE = re.compile(r"^[А-Я]\d{3}[А-Я]{2}\d{2,3}$")

def fix(txt: str) -> str:
    txt = ''.join(c for c in txt.translate(LAT2CYR).upper() if KEEP.fullmatch(c))
    out = []
    for i, m in enumerate(TPL):
        if i >= len(txt):
            break
        ch = txt[i]
        ch = DIG2LET.get(ch, ch) if m == "L" else LET2DIG.get(ch, ch)
        if (m == "L" and ch not in "АВЕКМНОРСТХ") or (m != "L" and ch not in "0123456789"):
            ch = "?"
        out.append(ch)
    return ''.join(c for c in out if c != "?")

# ═══════════════════════════════  ПАРАМЕТРЫ  ═══════════════════════════════════
LOCK_SEC  = 3 
LOST_SEC  = 3 
PAD, UPS  = 10, 3
IMGSZ, CONF = 960, 0.25
KEY_DIV   = 8
VOTES_OK  = 3

# ═══════════════════════════════  ВСПОМОГАТЕЛЬНЫЕ СТРУКТУРЫ  ═════════════════════
def bkey(x1,y1,x2,y2):
    return (x1//KEY_DIV, y1//KEY_DIV, x2//KEY_DIV, y2//KEY_DIV)

cand_boxes  = {}                # plate_candidate -> {'first','last'}
boxes_temp  = defaultdict(list) # key -> [ocr1, ocr2, ...]
boxes_fixed = {}                # key -> plate
cars        = {}                # plate -> {'entered','last'}

# ═══════════════════════════════  ЛОГИКА ПРИЕЗД/ВЫЕЗД  ═══════════════════════════════
def arrive(plate: str, t: float):
    if plate not in plates_cache and len(plates_cache) < CAPACITY:
        plates_cache.append(plate)
        db_set_plates(plates_cache)  # обновляем через FastAPI
        print(f"[{time.strftime('%H:%M:%S')}] ⇢ {plate} прибыл  (свободно {CAPACITY-len(plates_cache)})")
        cars[plate] = {'entered': t, 'last': t}

def depart(plate: str, t: float):
    if plate in plates_cache:
        plates_cache.remove(plate)
        db_set_plates(plates_cache)
        dur = int(t - cars[plate]['entered']); m, s = divmod(dur, 60)
        print(f"[{time.strftime('%H:%M:%S')}] ⇠ {plate} уехал  (стоял {m}м{s}с; свободно {CAPACITY-len(plates_cache)})")
    cars.pop(plate, None)

# ═══════════════════════════════  ЗАХВАТ ВИДЕО  ═══════════════════════════════════
cap = cv2.VideoCapture(0)
if not cap.isOpened():
    raise RuntimeError("Камера не найдена")

print("▶︎  q — выход\n")
t_prev = time.time()

while True:
    ok, frame = cap.read()
    if not ok:
        break
    t_now = time.time()
    res = detector(frame, imgsz=IMGSZ, conf=CONF, verbose=False)[0]

    keys_seen = set()
    # ─── обход всех боксов YOLO ────────────────────────────────────
    for box in res.boxes.xyxy.cpu().int():
        x1,y1,x2,y2 = box.tolist()
        key = bkey(x1,y1,x2,y2)
        keys_seen.add(key)

        if key in boxes_fixed:
            plate = boxes_fixed[key]
            cars.setdefault(plate, {'entered': t_now, 'last': t_now})
            cars[plate]['last'] = t_now
            continue

        crop = frame[max(0,y1-PAD):y2+PAD, max(0,x1-PAD):x2+PAD]
        up   = cv2.resize(crop, None, fx=UPS, fy=UPS)
        raw  = ''.join(ocr.readtext(
                    cv2.cvtColor(up, cv2.COLOR_BGR2GRAY),
                    detail=0, decoder='beamsearch',
                    allowlist='АВЕКМНОРСТХ0123456789'
                )).upper()
        plate = fix(raw)
        if not PLATE_RE.match(plate):
            continue

        votes = boxes_temp[key]
        votes.append(plate)
        if len(votes) > VOTES_OK:
            votes.pop(0)
        if votes.count(plate) == VOTES_OK:
            boxes_fixed[key] = plate
            boxes_temp.pop(key, None)
            arrive(plate, t_now)
        else:
            c = cand_boxes.get(plate)
            if c:
                c['last'] = t_now
            else:
                cand_boxes[plate] = {'first': t_now, 'last': t_now}

    # ─── удаляем устаревшие записи temp/fixed ─────────────────────
    for key in list(boxes_fixed):
        if key not in keys_seen:
            pass
    for key in list(boxes_temp):
        if key not in keys_seen:
            boxes_temp.pop(key, None)

    # ─── проверка уезда ───────────────────────────────────────────
    for plate, info in list(cars.items()):
        if t_now - info['last'] > LOST_SEC:
            depart(plate, t_now)
            for k, p in list(boxes_fixed.items()):
                if p == plate:
                    boxes_fixed.pop(k, None)

    # ─── FPS для контроля ────────────────────────────────────────
    if t_now - int(t_prev) >= 1:
        print(f"FPS ≈ {1 / max(1e-3, (t_now - t_prev)):.1f}")
        t_prev = t_now

    cv2.imshow("Parking", frame)
    if cv2.waitKey(1) & 0xFF == ord('q'):
        break

cap.release()
cv2.destroyAllWindows()
