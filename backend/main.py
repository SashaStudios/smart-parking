# main.py
from fastapi import FastAPI, HTTPException
from pydantic import BaseModel
import sqlite3, time, math
from typing import List, Optional

# ───────────────────────────────────────────────────────────────────────────────
#   УКАЖИТЕ ЗДЕСЬ ПУТЬ К ВАШЕМУ ФАЙЛУ parking.db
import os

DB_PATH = os.environ.get("PARKING_DB", "parking.db")
# ───────────────────────────────────────────────────────────────────────────────

app = FastAPI(title="Parking FastAPI – Registration + Profiles + Cars + Billing")


# ───────────────────────────────────────────────────────────────────────────────
#   Pydantic‐модели для запросов/ответов
# ───────────────────────────────────────────────────────────────────────────────
class RegisterRequest(BaseModel):
    phone: str
    code: str


class RegisterResponse(BaseModel):
    phone: str
    internal_id: int


class ProfileOut(BaseModel):
    phone: str
    balance_rub: int
    created_at: str


class CarsResponse(BaseModel):
    phone: str
    cars: List[str]


class AddCarRequest(BaseModel):
    phone: str
    plate_number: str


class StatusResponse(BaseModel):
    status: str


class ParkingOut(BaseModel):
    id: str
    address: str
    capacity: int
    price: int
    plates: List[str]


class UpdatePlates(BaseModel):
    parking_id: str
    plates: List[str]


class CreateParkingRequest(BaseModel):
    id: str
    address: str
    capacity: int
    price: int


class TopUpRequest(BaseModel):
    phone: str
    amount: int

class ParkingHistoryItemOut(BaseModel):
    plateNumber: str
    parkingId:   str
    startTs:     int
    endTs:       int
    chargeRub:   int

# ───────────────────────────────────────────────────────────────────────────────
#   Вспомогательная функция: возвращает sqlite3.Connection
# ───────────────────────────────────────────────────────────────────────────────
def get_db_connection():
    conn = sqlite3.connect(DB_PATH, check_same_thread=False)
    conn.row_factory = sqlite3.Row
    return conn


@app.on_event("startup")
def startup_create_tables():
    """
    При запуске FastAPI создаём все таблицы, если их ещё нет,
    и добавляем начальную запись о парковке с ID="0001", если её нет.
    """
    conn = get_db_connection()
    cur = conn.cursor()

    # Таблица users
    cur.execute("""
        CREATE TABLE IF NOT EXISTS users (
            phone_number TEXT PRIMARY KEY,
            internal_id  INTEGER NOT NULL UNIQUE
        )
    """)

    # Таблица profiles
    cur.execute("""
        CREATE TABLE IF NOT EXISTS profiles (
            phone_number TEXT PRIMARY KEY,
            balance_rub  INTEGER NOT NULL DEFAULT 0,
            created_at   TEXT NOT NULL DEFAULT (datetime('now'))
        )
    """)

    # Таблица cars
    cur.execute("""
        CREATE TABLE IF NOT EXISTS cars (
            plate_number TEXT PRIMARY KEY,
            phone_number TEXT NOT NULL
        )
    """)

    # Таблица parkings
    cur.execute("""
        CREATE TABLE IF NOT EXISTS parkings (
            id        TEXT PRIMARY KEY,
            address   TEXT,
            capacity  INTEGER,
            price     INTEGER NOT NULL DEFAULT 0,
            plates    TEXT    -- CSV-строка с номерами машин через ';'
        )
    """)

    # Таблица parking_history
    cur.execute("""
        CREATE TABLE IF NOT EXISTS parking_history (
            hist_id       INTEGER PRIMARY KEY AUTOINCREMENT,
            plate_number  TEXT,
            start_ts      TEXT,
            end_ts        TEXT,
            parking_id    TEXT,
            charge_rub    INTEGER DEFAULT 0
        )
    """)

    # Если парковка с id="0001" ещё не существует, добавляем её «по умолчанию»
    cur.execute("SELECT 1 FROM parkings WHERE id = ?", ("0001",))
    if not cur.fetchone():
        # Пример: адрес="Учебная парковка", вместимость=5, цена=40
        cur.execute("""
            INSERT INTO parkings(id, address, capacity, price, plates)
            VALUES(?, ?, ?, ?, ?)
        """, ("0001", "Учебная парковка", 5, 40, ""))

    conn.commit()
    conn.close()


# ───────────────────────────────────────────────────────────────────────────────
#   1) POST /register — регистрация по номеру + проверка кода «1111»
# ───────────────────────────────────────────────────────────────────────────────
@app.post("/register", response_model=RegisterResponse)
def register_user(req: RegisterRequest):
    phone = req.phone.strip()
    code = req.code.strip()

    if code != "1111":
        raise HTTPException(status_code=400, detail="Invalid code; expected '1111'")

    conn = get_db_connection()
    cur = conn.cursor()

    # 1) Вставляем телефон в users (или игнорируем, если уже есть)
    cur.execute("""
        INSERT OR IGNORE INTO users(phone_number, internal_id)
        VALUES (?, (SELECT IFNULL(MAX(internal_id), 0) + 1 FROM users))
    """, (phone,))
    conn.commit()

    # 2) Получаем присвоенный internal_id
    cur.execute("SELECT internal_id FROM users WHERE phone_number = ?", (phone,))
    row = cur.fetchone()
    if not row:
        conn.close()
        raise HTTPException(status_code=500, detail="Failed to create or fetch user internal_id")
    internal_id = row["internal_id"]

    # 3) Создаём профиль, если его ещё нет
    cur.execute(
        "INSERT OR IGNORE INTO profiles(phone_number, balance_rub) VALUES (?, 0)",
        (phone,)
    )
    conn.commit()
    conn.close()

    return RegisterResponse(phone=phone, internal_id=internal_id)


# ───────────────────────────────────────────────────────────────────────────────
#   2) GET /profile/{phone} — вернуть JSON с балансом и датой создания профиля
# ───────────────────────────────────────────────────────────────────────────────
@app.get("/profile/{phone}", response_model=ProfileOut)
def get_profile(phone: str):
    conn = get_db_connection()
    cur = conn.cursor()
    cur.execute("SELECT phone_number, balance_rub, created_at FROM profiles WHERE phone_number = ?", (phone,))
    row = cur.fetchone()
    conn.close()

    if not row:
        raise HTTPException(status_code=404, detail="Profile not found")

    return ProfileOut(
        phone=row["phone_number"],
        balance_rub=row["balance_rub"],
        created_at=row["created_at"]
    )


# ───────────────────────────────────────────────────────────────────────────────
#   3) GET /cars/{phone} — вернуть список номеров машин, привязанных к данному телефону
# ───────────────────────────────────────────────────────────────────────────────
@app.get("/cars/{phone}", response_model=CarsResponse)
def get_cars(phone: str):
    conn = get_db_connection()
    cur = conn.cursor()
    cur.execute("SELECT plate_number FROM cars WHERE phone_number = ?", (phone,))
    rows = cur.fetchall()
    conn.close()

    plates = [r["plate_number"] for r in rows]
    return CarsResponse(phone=phone, cars=plates)


# ───────────────────────────────────────────────────────────────────────────────
#   4) POST /cars/add — добавить новую машину в таблицу cars
# ───────────────────────────────────────────────────────────────────────────────
@app.post("/cars/add", response_model=StatusResponse)
def add_car(req: AddCarRequest):
    phone = req.phone.strip()
    plate = req.plate_number.strip().upper()

    conn = get_db_connection()
    cur = conn.cursor()

    # Проверяем, что пользователь существует
    cur.execute("SELECT 1 FROM users WHERE phone_number = ?", (phone,))
    if not cur.fetchone():
        conn.close()
        raise HTTPException(status_code=404, detail="User not found")

    try:
        cur.execute("INSERT INTO cars(plate_number, phone_number) VALUES(?, ?)", (plate, phone))
        conn.commit()
    except sqlite3.IntegrityError:
        conn.close()
        raise HTTPException(status_code=400, detail="Plate number already exists")

    conn.close()
    return StatusResponse(status="ok")


# ───────────────────────────────────────────────────────────────────────────────
#   4.1) POST /parkings/create — создать новую парковку (если нужно)
# ───────────────────────────────────────────────────────────────────────────────
@app.post("/parkings/create", response_model=StatusResponse)
def create_parking(req: CreateParkingRequest):
    pid = req.id.strip()
    address = req.address.strip()
    capacity = req.capacity
    price = req.price

    conn = get_db_connection()
    cur = conn.cursor()

    # Проверяем, что такая парковка ещё не создана
    cur.execute("SELECT 1 FROM parkings WHERE id = ?", (pid,))
    if cur.fetchone():
        conn.close()
        raise HTTPException(status_code=400, detail="Parking ID already exists")

    cur.execute(
        "INSERT INTO parkings(id, address, capacity, price, plates) VALUES (?, ?, ?, ?, ?)",
        (pid, address, capacity, price, "")
    )
    conn.commit()
    conn.close()
    return StatusResponse(status="ok")


# ───────────────────────────────────────────────────────────────────────────────
#   5) GET /parkings/{pid} — вернуть JSON с информацией о парковке (включая price)
# ───────────────────────────────────────────────────────────────────────────────
@app.get("/parkings/{pid}", response_model=ParkingOut)
def read_parking(pid: str):
    conn = get_db_connection()
    cur = conn.cursor()
    cur.execute("SELECT id, address, capacity, price, plates FROM parkings WHERE id = ?", (pid,))
    row = cur.fetchone()
    conn.close()

    if not row:
        raise HTTPException(status_code=404, detail="Parking not found")

    plates_csv = row["plates"] or ""
    plates_list = plates_csv.split(";") if plates_csv else []

    return ParkingOut(
        id=row["id"],
        address=row["address"],
        capacity=row["capacity"],
        price=row["price"],
        plates=plates_list
    )


# ───────────────────────────────────────────────────────────────────────────────
#   6) POST /parkings/update — обновить список plates у парковки
#      • Вставка новых заездов в parking_history
#      • Обновление записей (end_ts, charge_rub) при выезде
#      • Списание денег с баланса владельцев
# ───────────────────────────────────────────────────────────────────────────────
@app.post("/parkings/update", status_code=200)
def update_parking(data: UpdatePlates):
    """
    data.parking_id — ID парковки (ожидается "0001")
    data.plates     — полный список номеров, которые сейчас «на парковке»
    """
    # Собираем CSV из переданного списка
    new_list = [p.strip().upper() for p in data.plates]
    CSV_new = ";".join(new_list)

    conn = get_db_connection()
    cur = conn.cursor()

    # Проверим, что парковка существует и получим старое значение plates и цену
    cur.execute("SELECT plates, price FROM parkings WHERE id = ?", (data.parking_id,))
    row = cur.fetchone()
    if not row:
        conn.close()
        raise HTTPException(status_code=404, detail="Parking not found")

    old_csv = row["plates"] or ""
    price_per_hour = row["price"]
    old_list = [s for s in old_csv.split(";") if s.strip()]

    # 1) Определяем номера «новых заездов» (те, что есть в new_list, но не было в old_list)
    to_arrive = [p for p in new_list if p not in old_list]

    # 2) Определяем номера «уехавших» (те, что были в old_list, но нет в new_list)
    to_depart = [p for p in old_list if p not in new_list]

    now_ts = int(time.time())

    # 3) Для каждого номера из to_arrive добавляем новую запись в parking_history
    for plate in to_arrive:
        try:
            cur.execute("""
                INSERT INTO parking_history(plate_number, start_ts, end_ts, parking_id, charge_rub)
                VALUES (?, ?, NULL, ?, NULL)
            """, (plate, now_ts, data.parking_id))
        except Exception as e:
            # Если что-то пошло не так (например, ошибка SQLite), зафиксируем и продолжим
            print(f"[update_parking] Ошибка при вставке history для {plate}: {e}")

    # 4) Для каждого номера из to_depart обновляем соответствующую запись в parking_history
    for plate in to_depart:
        # Найдём последнюю незавершённую запись (end_ts IS NULL) для этого plate + parking_id
        cur.execute("""
            SELECT hist_id, start_ts
            FROM parking_history
            WHERE plate_number = ? AND parking_id = ? AND end_ts IS NULL
            ORDER BY hist_id DESC LIMIT 1
        """, (plate, data.parking_id))
        hist_row = cur.fetchone()
        if hist_row:
            ph_id = hist_row["hist_id"]
            start_ts_str = hist_row["start_ts"]
            try:
                time_start = int(start_ts_str)
            except:
                # Если start_ts хранится как текст, но всё равно преобразуем
                try:
                    time_start = int(float(start_ts_str))
                except:
                    time_start = now_ts

            time_end = now_ts
            # Вычисляем количество секунд стоянки
            seconds_delta = time_end - time_start

            # Считаем сумму без округления вверх: рубли = floor((price_per_hour * seconds_delta) / 3600)
            amount = (price_per_hour * seconds_delta) // 3600

            # Обновляем строку в history
            try:
                cur.execute("""
                    UPDATE parking_history
                    SET end_ts = ?, charge_rub = ?
                    WHERE hist_id = ?
                """, (time_end, amount, ph_id))
            except Exception as e:
                print(f"[update_parking] Ошибка при обновлении history для hist_id={ph_id}: {e}")

            # Списываем деньги с баланса владельца машины, если есть запись в cars
            cur.execute("SELECT phone_number FROM cars WHERE plate_number = ?", (plate,))
            owner_row = cur.fetchone()
            if owner_row:
                owner_phone = owner_row["phone_number"]
                # Получим текущий баланс
                cur.execute("SELECT balance_rub FROM profiles WHERE phone_number = ?", (owner_phone,))
                pr = cur.fetchone()
                if pr:
                    current_balance = pr["balance_rub"]
                    new_balance = current_balance - amount
                    if new_balance < 0:
                        new_balance = 0
                    try:
                        cur.execute("UPDATE profiles SET balance_rub = ? WHERE phone_number = ?", (new_balance, owner_phone))
                    except Exception as e:
                        print(f"[update_parking] Ошибка при списании баланса для {owner_phone}: {e}")

    # 5) Наконец, записываем новый CSV в таблицу parkings (даже если CSV_new == "")
    try:
        cur.execute("UPDATE parkings SET plates = ? WHERE id = ?", (CSV_new, data.parking_id))
    except Exception as e:
        print(f"[update_parking] Ошибка при обновлении parkings.plates: {e}")

    conn.commit()
    conn.close()
    return {"status": "ok"}


# ───────────────────────────────────────────────────────────────────────────────
#   7) POST /topup — пополнить баланс пользователя
# ───────────────────────────────────────────────────────────────────────────────
@app.post("/topup", response_model=StatusResponse)
def top_up_balance(req: TopUpRequest):
    phone = req.phone.strip()
    amount = req.amount

    if amount < 10:
        raise HTTPException(status_code=400, detail="Minimum top-up amount is 10₽")

    conn = get_db_connection()
    cur = conn.cursor()

    # Проверяем существование профиля
    cur.execute("SELECT balance_rub FROM profiles WHERE phone_number = ?", (phone,))
    row = cur.fetchone()
    if not row:
        conn.close()
        raise HTTPException(status_code=404, detail="Profile not found")

    new_balance = row["balance_rub"] + amount
    cur.execute("UPDATE profiles SET balance_rub = ? WHERE phone_number = ?", (new_balance, phone))
    conn.commit()
    conn.close()

    return StatusResponse(status="ok")


# ───────────────────────────────────────────────────────────────────────────────
#   8) DELETE /user/{phone} — удалить аккаунт целиком
# ───────────────────────────────────────────────────────────────────────────────
@app.delete("/user/{phone}", response_model=StatusResponse)
def delete_user(phone: str):
    conn = get_db_connection()
    cur = conn.cursor()

    # Узнаём все plate_number, которые привязаны к этому phone
    cur.execute("SELECT plate_number FROM cars WHERE phone_number = ?", (phone,))
    plates_rows = cur.fetchall()
    plates = [r["plate_number"] for r in plates_rows]

    # Удаляем из parking_history все записи с этими plate_number
    if plates:
        q_marks = ",".join("?" for _ in plates)
        cur.execute(f"DELETE FROM parking_history WHERE plate_number IN ({q_marks})", plates)

    # Удаляем все машины
    cur.execute("DELETE FROM cars WHERE phone_number = ?", (phone,))
    # Удаляем профиль
    cur.execute("DELETE FROM profiles WHERE phone_number = ?", (phone,))
    # Удаляем пользователя
    cur.execute("DELETE FROM users WHERE phone_number = ?", (phone,))

    conn.commit()
    conn.close()
    return StatusResponse(status="ok")

@app.get("/history/{phone}", response_model=List[ParkingHistoryItemOut])
def get_history(phone: str):
    """
    Возвращает список всех парковок (с завершёнными end_ts) для машин, 
    у которых owner == phone. 
    """
    conn = get_db_connection()
    cur = conn.cursor()
    # Сначала находим все номера машин, привязанные к этому телефону:
    cur.execute("SELECT plate_number FROM cars WHERE phone_number = ?", (phone,))
    car_rows = cur.fetchall()
    if not car_rows:
        conn.close()
        return []  # У пользователя нет ни одной машины
    plates = [r["plate_number"] for r in car_rows]

    # Теперь получаем из parking_history все записи (completed и неcompleted):
    q_marks = ",".join("?" for _ in plates)
    query = f"""
        SELECT plate_number, parking_id, start_ts, end_ts, charge_rub
        FROM parking_history
        WHERE plate_number IN ({q_marks})
        ORDER BY hist_id DESC
    """
    cur.execute(query, plates)
    rows = cur.fetchall()
    conn.close()

    result = []
    for r in rows:
        # Здесь предполагается, что charge_rub хранится как INTEGER, а end_ts может быть NULL
        result.append({
            "plateNumber":  r["plate_number"],
            "parkingId":    r["parking_id"],
            "startTs":      r["start_ts"],
            "endTs":        r["end_ts"]  or 0,
            "chargeRub":    r["charge_rub"] or 0
        })
    return result