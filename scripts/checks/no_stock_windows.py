"""What the app opens and shows is its own: no window, menu or control of Android or of the plain library. What is still left stands in LEFT, each with its reason."""
import re

from common import code_only, text, tracked

HOME = "android/app/src/main/java/app/relay/"
# From the library only what has no look of its own: letters, colours, the ring under a touch, the way a row slides.
PLAIN = {"Text", "Icon", "LocalContentColor", "LocalTextStyle", "MaterialTheme", "Typography", "Shapes", "MotionScheme", "lightColorScheme", "darkColorScheme", "ripple",
         "ExperimentalMaterial3Api", "ExperimentalMaterial3ExpressiveApi", "SwipeToDismissBox", "SwipeToDismissBoxValue", "rememberSwipeToDismissBoxState"}
STOCK = re.compile(
    r"\bandroidx\.compose\.material3?\.(?P<library>\w+)"
    r"|\bandroid\.widget\.(?!ImageView\b|RemoteViews\b)(?P<widget>\w+)"
    r"|\bandroid\.app\.(?P<dialog>\w*Dialog)\b"
    r"|\b(?P<window>ACTION_RINGTONE_PICKER|createChooser|ACTION_CHOOSER|ACTION_PICK|ACTION_GET_CONTENT|ACTION_CREATE_DOCUMENT|ACTION_OPEN_DOCUMENT\w*"
    r"|CreateDocument|OpenDocument|OpenDocumentTree|OpenMultipleDocuments|GetContent|GetMultipleContents|PickVisualMedia|PickMultipleVisualMedia|PickContact|TakePicture|TakeVideo)\b"
)

GALLERY = "the gallery is built on the branch photos"
PLACE = "a folder outside the app: only Android can hand it over"
SMALL = "the small parts come next on the branch owntime"
LATER = "sharing, saving and the sound list come after them on the branch owntime"
# file: {what: why it is still there}. An entry that is not needed any more is a fault too: it is to be taken out.
LEFT = {
    "MainActivity.kt": {"Toast": SMALL},
    "calls/CallScreen.kt": {"Checkbox": SMALL},
    "ui/Cards.kt": {"ACTION_PICK": "the contacts are built on the branch photos"},
    "ui/Codes.kt": {"PickVisualMedia": GALLERY},
    "ui/Composer.kt": {"PickMultipleVisualMedia": GALLERY, "PickVisualMedia": GALLERY, "OpenMultipleDocuments": "files of other apps: only Android can hand them over"},
    "ui/Conversation.kt": {"CreateDocument": LATER, "OpenDocumentTree": PLACE},
    "ui/Devices.kt": {"CreateDocument": LATER, "OpenDocumentTree": PLACE},
    "ui/EventRecord.kt": {"createChooser": LATER},
    "ui/Export.kt": {"CreateDocument": LATER},
    "ui/GroupLink.kt": {"createChooser": LATER},
    "ui/Onboarding.kt": {"OpenDocument": "a file of another place: only Android can hand it over"},
    "ui/Parts.kt": {"ModalBottomSheet": "only the frame that holds a sheet; its cloth, thread and handle are our own", "rememberModalBottomSheetState": "belongs to that frame",
                    "RadioButton": SMALL, "DropdownMenu": SMALL, "DropdownMenuItem": SMALL, "FloatingActionButton": SMALL},
    "ui/People.kt": {"createChooser": LATER},
    "ui/Root.kt": {"Snackbar": SMALL, "SnackbarHost": SMALL, "SnackbarHostState": SMALL, "SnackbarResult": SMALL},
    "ui/Send.kt": {"Slider": SMALL, "SliderDefaults": SMALL, "RangeSlider": SMALL},
    "ui/SettingsPage.kt": {"Slider": SMALL, "SliderDefaults": SMALL},
    "ui/Sounds.kt": {"ACTION_RINGTONE_PICKER": LATER},
    "ui/Status.kt": {"PickMultipleVisualMedia": GALLERY, "PickVisualMedia": GALLERY, "LinearProgressIndicator": SMALL},
    "ui/StatusTab.kt": {"PickMultipleVisualMedia": GALLERY, "PickVisualMedia": GALLERY, "DropdownMenu": SMALL},
    "ui/Trouble.kt": {"CreateDocument": LATER},
    "ui/VaultPage.kt": {"CreateDocument": LATER, "OpenMultipleDocuments": "files of other apps: only Android can hand them over"},
    "ui/Wallpaper.kt": {"PickVisualMedia": GALLERY},
    "ui/You.kt": {"PickVisualMedia": GALLERY},
    "work/ShareProvider.kt": {"createChooser": LATER},
}


def check():
    bad, used = [], set()
    for path in tracked("android/app/src/main/java"):
        if not path.endswith(".kt"):
            continue
        short = path.removeprefix(HOME)
        source = code_only(text(path) or "")
        for m in STOCK.finditer(source):
            word = m.group(m.lastgroup)
            if m.lastgroup == "library" and word in PLAIN:
                continue
            if word in LEFT.get(short, {}):
                used.add((short, word))
            else:
                bad.append((path, source.count("\n", 0, m.start()) + 1, f"{word} is not our own: build it in the look of the app (ui/When.kt and ui/Parts.kt show how)"))
    bad += [("scripts/checks/no_stock_windows.py", 1, f"{word} is gone from {f}: take it out of LEFT") for f, words in LEFT.items() for word in words if (f, word) not in used]
    return bad
