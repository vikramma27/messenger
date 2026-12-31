"""Films and sounds are asked with reading {} (ui/Attach.kt): MediaMetadataRetriever can be closed by "use" only since Android 10, and on Android 8 and 9 the answer is lost."""
import re

from common import lines, tracked

NEW_ONLY = re.compile(r"\b(MediaMetadataRetriever|MediaDrm|ContentProviderClient)\(\)?\)?\.(use|close)\b|\b(reader|retriever)\??\.close\(\)")


def check():
    return [(path, n, "ask with reading {} or call release(): this cannot be closed before Android 10")
            for path in tracked("android/app/src/main/java") if path.endswith(".kt")
            for n, line in lines(path) if NEW_ONLY.search(line)]
