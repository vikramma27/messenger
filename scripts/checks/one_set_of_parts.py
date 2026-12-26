"""Buttons, switches, cards and bars look the same everywhere: they come from ui/Parts.kt, no page takes the library's own."""
import re

from common import lines, tracked

OWN = "android/app/src/main/java/app/relay/ui/Parts.kt"
LIBRARY = re.compile(r"^import androidx\.compose\.material3?\.(\w*Button|Switch|Checkbox|Card|\w+Card|TopAppBar|\w+TopAppBar|NavigationBar|NavigationRail|\w*Chip|TextField|OutlinedTextField|AlertDialog|ModalBottomSheet|TabRow|ListItem)\b")


def check():
    return [(path, n, f"{m.group(1)} of the library: use the part in ui/Parts.kt")
            for path in tracked("android/app/src/main/java") if path.endswith(".kt") and path != OWN
            for n, line in lines(path)
            for m in [LIBRARY.match(line)] if m]
