"""Generate the synthetic HEIC test fixtures without any source images."""

from io import BytesIO
from pathlib import Path

from PIL import Image
from pillow_heif import from_bytes

OUTPUT_DIR = Path(__file__).resolve().parents[1] / "src/test/resources/photos"
ORIENTATION_TAG = 0x0112
CLOCKWISE_QUARTER_TURN = 6
HEIF_CLOCKWISE_ROTATION_BOX = b"\x00\x00\x00\x09irot\x03"


def encode(image, orientation_in_container):
    exif = Image.Exif()
    exif[ORIENTATION_TAG] = CLOCKWISE_QUARTER_TURN

    heif = from_bytes(image.mode, image.size, image.tobytes())
    output = BytesIO()
    if orientation_in_container:
        # Image-level orientation is used by the encoder to emit irot.
        # Keep the EXIF tag too, so the test detects double rotation.
        heif.info["exif"] = exif.tobytes()
        heif.save(output, quality=90)
    else:
        # File-level EXIF is attached without creating an irot property.
        heif.save(output, quality=90, exif=exif)

    data = output.getvalue()
    has_exif_orientation = exif.tobytes().removeprefix(b"Exif\x00\x00") in data
    has_container_rotation = HEIF_CLOCKWISE_ROTATION_BOX in data
    if not has_exif_orientation or has_container_rotation != orientation_in_container:
        raise RuntimeError("Encoder did not produce the expected orientation metadata")
    return data


def main():
    image = Image.new("RGB", (128, 64), "red")
    image.paste("blue", (64, 0, 128, 64))

    fixtures = {
        "rotated.heic": encode(image, orientation_in_container=True),
        "exif-oriented.heic": encode(image, orientation_in_container=False),
    }
    for filename, data in fixtures.items():
        (OUTPUT_DIR / filename).write_bytes(data)


if __name__ == "__main__":
    main()
