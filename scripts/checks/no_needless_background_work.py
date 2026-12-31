"""Nothing runs in the background without a written reason.

Counts the services and receivers of the manifests, and in android/*/src/main every WorkManager
request, alarm, foreground service and job. More of one than the list allows, or one that is not in
the list, fails. To add one, write it here with its reason.
"""
import re

from common import code_only, line_of, text, tracked

# what was found -> (how many places, why it is needed)
ALLOWED = {
    "manifest .work.LinkService": (1, "keeps the app's own connection where Google does not wake the phone"),
    "manifest .calls.CallService": (1, "a call goes on when the app is left"),
    "manifest .work.PlaceService": (1, "live location, only while the person shares it"),
    "manifest .work.ListenService": (1, "a listening room goes on with the screen off, while the person is in it"),
    "manifest .work.VoiceService": (1, "a voice message goes on with the screen off"),
    "manifest .work.ReelService": (1, "a recorded call goes on playing with the screen off"),
    "manifest androidx.work.impl.foreground.SystemForegroundService": (1, "the model download, told to Android as data sync"),
    "manifest .work.SendService": (1, "finishes sending files after the app was left; only while something is sent"),
    "manifest .work.WakeService": (1, "takes the wake-up signal, so that the own connection need not stay open"),
    "manifest .work.BootReceiver": (1, "starts the connection and the alarms again after a restart or update"),
    "manifest .work.ActionReceiver": (1, "buttons on notifications"),
    "manifest .work.DueReceiver": (1, "the alarm of scheduled messages and reminders"),
    "manifest .work.UpdateReceiver": (1, "Android's answer to a new version of the app that was handed to it"),
    "manifest .work.SosTile": (1, "the tile of the silent SOS; Android binds it only while the quick settings are open or it is touched"),
    "manifest .work.SosWidget": (1, "draws the widget of the silent SOS; Android calls it only when one is put on the home screen, never by a clock"),
    "manifest .work.SosReceiver": (1, "a touch on that widget, and Take it back in the quiet note"),
    "manifest .work.StepReceiver": (1, "a look at the step counter each quarter of an hour, only when the person turned the walk on"),
    "manifest .work.MorningReceiver": (1, "the alarm clock of a wake-up the person agreed to, also before the first unlocking after a restart"),
    "manifest .work.MorningService": (1, "a wake-up rings, for one minute at a time"),
    "foreground Morning.kt": (1, "a wake-up rings, for one minute at a time"),
    "alarm Morning.kt": (2, "one alarm for the next wake-up: the phone's alarm clock, or not exact when that is not allowed"),
    "start service MorningService": (1, "a wake-up rings"),
    "manifest .work.RingReceiver": (1, "the buttons Done and In 10 minutes on a reminder"),
    "periodic work Check": (1, "every 15 minutes, with a network: collects messages if the connection was stopped"),
    "periodic work Round": (1, "every 6 hours, with a network: whether there is a new version of the app; the person can switch it off"),
    "periodic work Daily": (1, "the daily backup, when battery and storage allow"),
    "periodic work Copy": (1, "every 6 hours, only when the person switched on the copy in their own Google Drive, and only when something is new"),
    "one-time work Round": (1, "a moment after the app was left, only when a newer version is known: fetches or installs it, as the person has switched it on"),
    "one-time work Copy": (1, "photos and files that are still missing in that copy, as soon as there is Wi-Fi"),
    "one-time work ModelWork": (1, "downloads a model the person asked for"),
    "one-time work StraightWork": (1, "a file too large for the service that the person wants, and that waits for Wi-Fi; only while one waits"),
    "one-time work Check": (1, "sends what is due when the alarm rings"),
    "alarm Timers.kt": (3, "one alarm for the next thing due: exact, or not exact when that is not allowed"),
    "alarm Strides.kt": (1, "the same look; it does not wake a sleeping phone"),
    "start service LinkService": (1, "the connection"),
    "start service CallService": (1, "a call"),
    "start service SendService": (1, "files on their way when the app is left"),
    "start service PlaceService": (4, "live location: started and refreshed, from the press on for an SOS that sends the place, and its live place"),
    "start service ListenService": (1, "being in a listening room"),
    "start service VoiceService": (1, "playing a voice message"),
    "start service ReelService": (1, "playing a recorded call"),
    "foreground Phone.kt": (1, "CallService shows its notification"),
    "foreground LinkService.kt": (1, "LinkService shows its notification"),
    "foreground Delivery.kt": (1, "SendService shows its notification"),
    "foreground PlaceService.kt": (1, "PlaceService shows its notification"),
    "foreground ListenService.kt": (1, "ListenService shows its notification"),
    "foreground VoiceService.kt": (1, "VoiceService shows its notification"),
    "foreground ReelService.kt": (1, "ReelService shows its notification"),
}
CODE = [
    (r"\bPeriodicWorkRequest(?:Builder)?\s*<\s*(\w+)", "periodic work {0}"),
    (r"\bOneTimeWorkRequest(?:Builder)?\s*<\s*(\w+)", "one-time work {0}"),
    (r"\b(?:PeriodicWorkRequest|OneTimeWorkRequest)(?:Builder)?\s*[.(]", "work without a named worker in {file}"),
    (r"\.(?:set|setExact|setWindow|setRepeating|setInexactRepeating|setAlarmClock|setAndAllowWhileIdle|setExactAndAllowWhileIdle)\s*\(\s*(?:AlarmManager\.|\w*AlarmClockInfo)", "alarm {file}"),
    (r"\b(?:startForegroundService|startService)\s*\([^\n]*?\b(\w+)::class", "start service {0}"),
    (r"(?<![\w.])startForeground\s*\(|\bServiceCompat\.startForeground\s*\(", "foreground {file}"),
    (r"\bJobScheduler\b|\bJobInfo\.Builder\b", "job in {file}"),
]


def check():
    seen = {}
    for path in tracked("android"):
        if not re.match(r"android/[^/]+/src/main/", path):
            continue
        if path.endswith("AndroidManifest.xml"):
            src = re.sub(r"<!--.*?-->", lambda m: re.sub(r"[^\n]", " ", m[0]), text(path), flags=re.S)
            for m in re.finditer(r"<(?:service|receiver)\b[^>]*>", src):
                if 'tools:node="remove"' not in m[0]:
                    name = re.search(r'android:name="([^"]+)"', m[0])[1]
                    seen.setdefault("manifest " + name, []).append((path, line_of(src, m.start())))
        elif path.endswith((".kt", ".java")):
            src = code_only(text(path))
            for pattern, key in CODE:
                for m in re.finditer(pattern, src):
                    what = key.format(*m.groups(), file=path.rsplit("/", 1)[1])
                    seen.setdefault(what, []).append((path, line_of(src, m.start())))
    return [(path, line, f"{what}: not in the allow list" if what not in ALLOWED else f"{what}: more places than allowed")
            for what, places in seen.items()
            for path, line in places[ALLOWED.get(what, (0, ""))[0]:]]
