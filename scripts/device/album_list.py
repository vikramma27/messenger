"""Every picture of the album: number, area, short name, line of the requirements (App_to_create), caption.
Shared by album.py (takes the pictures) and ../album_sheet.py (makes the sheets and the index). Numbers never move."""

FEATURES = """
01|onboarding|welcome|495|The first start
02|onboarding|mark|155|Your mark, name and handle
03|onboarding|permissions|350|Each permission, shown by what it does
04|onboarding|first-home|495|The chat list before the first chat
05|people|invitation|237|An invitation that connects one person
06|people|invite-opened|237|The invitation opened on the other side
07|people|connected|153|Connected and encrypted
10|chats|list|113|The chat list
11|chats|text-emoji-reply|104|Text, emoji, reply and reaction
12|chats|message-menu|104|What a held message offers
13|chats|edited|105|A changed message
14|chats|delete|105|Deleting a message
15|chats|forward|106|Sending a message on
16|chats|link-preview|116|A link with its preview
17|chats|pinned|111|A message kept at the top
18|chats|typing|109|The other side is writing
19|chats|details|108|Who has received and read it
20|chats|menu-mute|112|Chat menu: search, mute, later
21|chats|muted|112|A muted chat
22|chats|archived|113|A chat put away
23|chats|folder|113|A folder of chats
24|chats|search|107|Search over all chats
25|chats|search-in-chat|107|Search inside one chat
26|chats|starred|270|Starred messages
27|chats|contact|155|A contact and what you can set
28|chats|safety-code|155|The safety code of a contact
29|chats|offline|118|Written without a connection
30|media|attach-sheet|114|Everything that can be sent
31|media|photo-before|114|A photo before it goes
32|media|photo-sent|114|A photo in the chat
33|media|video-before|114|A film before it goes
34|media|video-sent|114|A film in the chat
35|media|document|114|A document
36|media|audio|114|A sound file
37|media|voice-recording|115|Recording a voice message
38|media|voice-sent|115|A voice message
39|media|location-pick|267|Choosing where you are
40|media|location-sent|267|A place in the chat
41|media|drawing|114|A drawing by hand
42|media|drawing-sent|114|The drawing as a sticker
43|media|contact-card|114|Sharing a contact
44|media|poll|270|A poll
45|media|event|270|An event
46|media|list|266|A shared list
47|media|viewer|265|A photo full screen
48|media|gallery|265|Photos, files and links of a chat
49|media|view-once|162|A photo that opens once
50|groups|new-group|101|Making a group
51|groups|group-chat|101|A group chat
52|groups|group-info|101|The group page
53|groups|group-link|101|Invitation link of a group
54|groups|temporary|268|A group that ends by itself
55|groups|notes-to-self|270|Notes to self
56|groups|group-call|132|A call of a group
60|status|tab|264|The status page
61|status|compose|264|Writing a status
62|status|who-sees|261|Who sees my status
63|status|photo|264|A photo status before it goes
64|status|view|264|A status as the contact sees it
65|status|seen-by|264|Who has seen it
70|later|send-later|270|Send a message later
71|later|scheduled|270|Messages that wait
72|later|remind|270|Remind me of a message
73|later|reminders|270|The reminders
75|notify|notification|119|A new message while away
76|notify|reply|119|Answering inside the notification
77|notify|settings|263|Notifications and sounds
78|notify|sounds|263|The sounds to choose from
79|notify|app-icon|515|The app among the others
80|notify|shortcuts|515|Short ways from the icon
81|calls|calling|133|Calling somebody
82|calls|incoming|133|Somebody calls
83|calls|voice|130|A voice call
84|calls|voice-more|135|More during a call
85|calls|speaker|136|Loudspeaker on
86|calls|away|140|The call goes on while away
87|calls|video|131|A video call
88|calls|video-incoming|133|An incoming video call
89|calls|picture-in-picture|139|The small window of a video call
90|calls|history|134|The call history
91|calls|game-choice|247|Choosing a game during a call
92|calls|game-in-call|247|Playing during a video call
100|games|play-page|225|The play page
101|games|new-table|238|A new table
102|games|hushword|243|Hushword, played alone with hints
103|games|lobby|238|A table waiting for the other
104|games|invitation|246|A game invitation in the chat
105|games|hushword-two|240|Hushword with two people
106|games|homeward|231|Homeward
107|games|shades|232|Shades
108|games|beadfall|243|Beadfall
109|games|rules|243|The rules of a game
110|games|chat|245|Writing inside a game
111|games|business|233|The business game
120|vault|start|176|The vault before it has a PIN
121|vault|pin|185|Choosing the PIN
122|vault|empty|186|The open vault
123|vault|note|184|A secret note
124|vault|photos|182|Protected photos
125|vault|document|183|A protected document
126|vault|folder|187|A folder in the vault
127|vault|export|188|What one item offers
128|vault|settings|191|Vault settings, second PIN
129|vault|locked|190|Locked again
135|assistant|start|197|The assistant before it is on
136|assistant|sum-up|209|Summing up a chat
137|assistant|ask|215|A question about the chats
138|assistant|help|212|Translate or explain a message
139|assistant|models|203|Models for this phone
140|assistant|replies|213|Suggested replies
141|assistant|finds|215|A birthday, taken out of the message it stands in
142|assistant|finds-tanglish|215|The same in Tanglish, with the day it comes to
143|assistant|finds-message|215|The way to the very message
144|assistant|finds-in-chat|215|Asked inside one chat
145|assistant|finds-nothing|215|Nothing is made up
145|settings|home|261|Settings
146|settings|you|155|The way to profile and pages
147|settings|profile|155|The profile
148|settings|privacy|261|Privacy settings
149|settings|privacy-more|162|Privacy settings, further down
150|settings|chats|263|Chat settings
151|settings|look|515|Text size and look
152|settings|wallpaper|515|Wallpaper of the chats
153|settings|connection|118|The connection
154|settings|assistant|197|Assistant settings
155|settings|about|436|About and open-source parts
156|settings|night|515|The app at night
160|lock|choose|158|What locks the app
161|lock|code|158|Choosing a code
162|lock|locked|158|The locked app
163|lock|hidden|261|A hidden chat leaves the list
170|devices|devices|269|Linked devices
171|devices|link-code|269|The code that links a second phone
172|devices|backup|120|Backup
173|devices|recovery-key|166|The recovery key
174|devices|storage|265|Storage and data
"""

LIST = [(int(n), area, name, int(line), caption) for n, area, name, line, caption in (l.split('|') for l in FEATURES.strip().splitlines())]
BY_NAME = {f'{area}-{name}': (n, area, name, line, caption) for n, area, name, line, caption in LIST}
# Known before any run: said in the index instead of a picture.
NEVER = {'games-business': 'taken out of the app (the business game is no longer part of it)'}
# What one run does: each begins with two new accounts and stays under half an hour; four run side by side.
RUNS = [
    'album:setup,onboarding,connect,chats',
    'album:setup,connect,media',
    'album:setup,connect,attach',
    'album:setup,connect,groups,status',
    'album:setup,connect,later,notify',
    'album:setup,connect,calls',
    'album:setup,connect,vault,devices',
    'album:setup,connect,games',
    'album:setup,connect,assistant',
    'album:setup,connect,settings,lock',
]


def file_name(key):
    if key.startswith('site-'): return key + '.png'  # for the website, not for the album
    n, area, name, _, _ = BY_NAME[key]
    return f'{n:03d}-{area}-{name}.png'
