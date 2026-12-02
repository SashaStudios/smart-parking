"""Reassemble the original detector checkpoint, validating its content before use."""
from hashlib import sha256
from pathlib import Path
import tempfile

CHECKSUM = "742efe05e4e6a39506e3201de47cbddebb958ed1b67aac60e1afaad5830a4d94"


def bundled_weights():
    directory = Path(__file__).resolve().parent / "weights"
    target = directory / "best.pt"
    if target.exists() and sha256(target.read_bytes()).hexdigest() == CHECKSUM:
        return target

    # Публикуем готовый файл одним переименованием: второй процесс не увидит половину модели.
    with tempfile.NamedTemporaryFile(dir=directory, delete=False) as handle:
        temp = Path(handle.name)
    try:
        digest = sha256()
        with temp.open("wb") as stream:
            for index in range(13):
                data = (directory / f"chunk-{index:02}").read_bytes()
                digest.update(data)
                stream.write(data)
        if digest.hexdigest() != CHECKSUM:
            raise ValueError("Контрольная сумма весов не совпала. Проверьте файлы vision/weights.")
        temp.replace(target)
    finally:
        temp.unlink(missing_ok=True)
    return target
