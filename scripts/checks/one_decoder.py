"""Pictures from other phones are decoded in one place, which reads their size first: ui/Decode.kt. A file of a few kilobytes can claim to be 65,000 dots wide."""
import re

from common import lines, tracked

OWN = "android/app/src/main/java/app/relay/ui/Decode.kt"
# Makes the photo that is sent, and sets the size it is decoded to itself.
SENDS = "android/app/src/main/java/app/relay/ui/Attach.kt"
DECODES = re.compile(r"\b(BitmapFactory|ImageDecoder)\s*\.\s*(decode\w+|createSource)")


def check():
    return [(path, n, f"{m.group(1)}: use decode, tiny or movingPicture of ui/Decode.kt")
            for path in tracked("android/app/src/main/java") if path.endswith(".kt") and path != OWN
            for n, line in lines(path)
            for m in [DECODES.search(line)] if m and not (path == SENDS and m.group(1) == "ImageDecoder")]
