"""Run an isolated parking session with the real FastAPI routes and SQLite."""
import tempfile
from pathlib import Path
from unittest.mock import patch

from fastapi.testclient import TestClient
from backend import main


def run():
    driver = "DEMO-DRIVER"
    plate = "DEMO-CAR"
    parking = "0001"
    with tempfile.TemporaryDirectory() as folder, patch.object(main, "DB_PATH", str(Path(folder) / "parking.db")), TestClient(main.app) as client:
        def post(path, payload):
            result = client.post(path, json=payload)
            result.raise_for_status()
            return result.json()

        post("/register", {"phone": driver, "code": "1111"})
        post("/cars/add", {"phone": driver, "plate_number": plate})
        post("/topup", {"phone": driver, "amount": 100})

        # Управляем только временем в серверном модуле: полчаса стоянки
        # воспроизводятся без ожидания и без изменения часов операционной системы.
        for minute, plates in ((0, [plate]), (1, [plate]), (30, [])):
            with patch.object(main, "time", wraps=main.time) as clock:
                clock.time.return_value = 1700000000 + minute * 60
                post("/parkings/update", {"parking_id": parking, "plates": plates})
            state = client.get(f"/parkings/{parking}").json()
            assert state["plates"] == plates
            print(f"{minute:02} мин   занято {len(plates)}/{state['capacity']}")

        history = client.get(f"/history/{driver}").json()
        balance = client.get(f"/profile/{driver}").json()["balance_rub"]
        assert len(history) == 1
        session = history[0]
        assert session["endTs"] - session["startTs"] == 1800
        assert session["chargeRub"] == 20 and balance == 80
        print(f"Одна сессия · 30 мин · начислено {session['chargeRub']} ₽ · остаток {balance} ₽")


if __name__ == "__main__":
    run()
