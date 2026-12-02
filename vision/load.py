"""Read parking-camera frames and publish confirmed plate changes to FastAPI."""
import os
import re
import time
from collections import defaultdict, deque

import cv2
import easyocr
import requests
from ultralytics import YOLO

from model_weights import bundled_weights

API_URL = os.environ.get("PARKING_API_URL", "http://127.0.0.1:8000").rstrip("/")
PARK_ID = os.environ.get("PARKING_ID", "0001")
LETTERS = "АВЕКМНОРСТУХ"
LATIN = "ABEKMHOPCTYX"
TO_CYRILLIC = str.maketrans(LATIN, LETTERS)
TO_LATIN = str.maketrans(LETTERS, LATIN)
DIGIT_AS_LETTER = {"8": "В", "5": "С", "0": "О", "1": "Т"}
LETTER_AS_DIGIT = {v: k for k, v in DIGIT_AS_LETTER.items()}
PLATE_RE = re.compile(rf"[{LETTERS}][0-9]{{3}}[{LETTERS}]{{2}}[0-9]{{2,3}}")
VOTES = 3
LOST_SECONDS = 3
BOX_GRID = 8


def normalize_plate(raw):
    text = re.sub(r"[\s-]", "", raw.upper().translate(TO_CYRILLIC))
    # Позиция задаёт тип символа. Потеря символа сдвигает весь номер,
    # поэтому незнакомый знак нельзя просто удалить и склеить остаток.
    letters_at = {0, 4, 5}
    plate = "".join(
        (DIGIT_AS_LETTER if i in letters_at else LETTER_AS_DIGIT).get(ch, ch)
        for i, ch in enumerate(text)
    )
    return plate if PLATE_RE.fullmatch(plate) else None


def read_plate(frame, bounds, reader):
    x1, y1, x2, y2 = bounds
    crop = frame[max(0, y1 - 10):y2 + 10, max(0, x1 - 10):x2 + 10]
    if not crop.size:
        return None
    gray = cv2.cvtColor(crop, cv2.COLOR_BGR2GRAY)
    enlarged = cv2.resize(gray, None, fx=3, fy=3)
    words = reader.readtext(enlarged, detail=0, decoder="beamsearch",
                            allowlist=LETTERS + LATIN + "0123456789")
    return normalize_plate("".join(words))


def run():
    detector = YOLO(os.environ.get("PLATE_WEIGHTS") or str(bundled_weights()))
    reader = easyocr.Reader(["ru", "en"], gpu=os.getenv("OCR_GPU", "1") != "0")
    # API принимает полный снимок парковки. Перед первым кадром нужна исходная
    # занятость: ошибка чтения не должна превращаться в команду «все уехали».
    with requests.Session() as api:
        response = api.get(f"{API_URL}/parkings/{PARK_ID}", timeout=5)
        response.raise_for_status()
        state = response.json()
        published = set(state["plates"])
        capacity = state["capacity"]
        source = os.environ.get("PARKING_VIDEO", "0")
        camera = cv2.VideoCapture(int(source) if source.isdecimal() else source)
        if not camera.isOpened():
            camera.release()
            raise RuntimeError(f"Не удалось открыть источник {source!r}")
        try:
            track(camera, detector, reader, api, published, capacity)
        finally:
            camera.release()
            cv2.destroyAllWindows()


def track(camera, detector, reader, api, published, capacity):
    occupied = set(published)
    last_seen = {}
    votes = defaultdict(lambda: deque(maxlen=VOTES))
    confirmed = {}
    retry_after = 0
    while True:
        ok, frame = camera.read()
        if not ok:
            break
        now = time.monotonic()
        result = detector(frame, imgsz=960, conf=0.25, verbose=False)[0]
        visible = set()
        preview = frame.copy()
        for bounds in result.boxes.xyxy.cpu().int().tolist():
            key = tuple(coord // BOX_GRID for coord in bounds)
            if key in visible:
                continue  # Два пересекающихся бокса одного кадра дают только один голос.
            visible.add(key)
            plate = confirmed.get(key)
            if plate is None:
                candidate = read_plate(frame, bounds, reader)
                history = votes[key]
                history.append(candidate)
                if candidate and history.count(candidate) == VOTES:
                    plate = confirmed[key] = candidate
            if plate:
                last_seen[plate] = now
                if len(occupied) < capacity:
                    occupied.add(plate)
            x1, y1, x2, y2 = bounds
            color = (100, 220, 130) if plate else (0, 190, 250)
            cv2.rectangle(preview, (x1, y1), (x2, y2), color, 2)
            label = plate.translate(TO_LATIN) if plate else "OCR"
            cv2.putText(preview, label, (x1, max(18, y1 - 6)), cv2.FONT_HERSHEY_SIMPLEX, 0.65, color, 2)

        # При исчезновении бокса его позиция освобождается сразу. Для выезда
        # самого автомобиля нужен более долгий пропуск, чтобы пережить дрожание рамки.
        for key in (votes.keys() | confirmed.keys()) - visible:
            votes.pop(key, None)
            confirmed.pop(key, None)
        for plate, seen in list(last_seen.items()):
            if now - seen > LOST_SECONDS:
                occupied.discard(plate)
                del last_seen[plate]
        if occupied != published and now >= retry_after:
            try:
                reply = api.post(f"{API_URL}/parkings/update", timeout=3,
                                 json={"parking_id": PARK_ID, "plates": sorted(occupied)})
                reply.raise_for_status()
                published = occupied.copy()
            except requests.RequestException as error:
                print(f"Не удалось обновить парковку: {error}")
                retry_after = now + 1
        cv2.imshow("Smart Parking", preview)
        if cv2.waitKey(1) & 0xFF == ord("q"):
            break


if __name__ == "__main__":
    run()
