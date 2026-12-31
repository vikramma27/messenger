"""People with words: what is said every day in Tamil, Tamil in Latin letters, Hindi and English, at home and at work. All words are our own.

Whoever changes a word: colloquial forms are meant to be colloquial ("எங்க இருக்க?", not the written "எங்கே இருக்கிறாய்?")."""
from cast import *
from draw import *
from folk import doodle, namaste, person
from people import *
from props import *

NAVY, WINE, PINE, VIOLET = "35506B", "7A2E3A", "2F5D50", "5B3A78"
talk = [(0, 0), (.12, 1, "|"), (.24, 0, "|"), (.36, 1, "|"), (.5, 0, "|"), (.62, 1, "|"), (.74, 0, "|"), (1, 0)]
blink = [(0, 0), (.45, 1, "|"), (.5, 0, "|"), (.9, 1, "|"), (.95, 0, "|"), (1, 0)]
half = [(0, 0), (.5, 1, "|"), (.98, 0, "|"), (1, 0)]
bow = [(0, 0), (.3, 5), (.6, 5), (1, 0)]
small = lambda d=6, n=2: beat(0, -d, n)


def hearts(*at, c=RED):
    return [G(P(heart(x, y, r), c, INK, 7, rim=True), at=(x, y), k=beat(.86, 1.14, 1 + i % 2), y=beat(0, -8)) for i, (x, y, r) in enumerate(at)]


def sign(text, x, y, s=100, c=GOLD, first=1):
    return G(words(text, x, y, s, c), at=(x, y), turn=swing(12, 1, first=first), y=beat(0, -8))


# ---------------------------------------------------------------- Tamil
p = "f-tamil"
S(p, "f-vanakkam", "woman who greets with folded hands", "வணக்கம்", "🙏 😊", "hello hi namaste welcome greeting vanakkam", 2.4,
  person("Turtleneck", "Bun", "Calm", 1, dark="E06A92", bindi=True, flowers=True, over=[namaste(262, 350, 1, "E06A92", .8)], move=dict(turn=bow)), cap("வணக்கம்", fill=GOLD))
S(p, "f-saaptiya", "grandmother who asks whether you have eaten", "சாப்பிட்டியா?", "🍛 😋", "food eat ate hungry lunch dinner saaptiya saapadu", 2.0,
  person("Explaining", "GrayBun", "Explaining", 2, cloth=LEAF, bindi=True, turns=("Smile", talk), tilt=swing(3)), G(put(bowl(), 422, 330, .9), y=small(5)), put(steam(422, 290), 0, 0), cap("சாப்பிட்டியா?"))
S(p, "f-enga", "man who points and asks where you are", "எங்க இருக்க?", "📍 🤨", "where are you enga location place", 1.8,
  person("DotJacket", "ShortCurly", "Suspicious", 2, cloth=SKY, turns=("Explaining", talk), move=rock(2)), G(put(pin(), 98, 130, .9), y=hops(20, 2)), cap("எங்க இருக்க?"))
S(p, "f-vandhutten", "young woman who has just come", "வந்துட்டேன்!", "🙋 🏃", "came arrived here reached vandhutten coming", 1.4,
  person("Hoodie", "BunFancy", "SmileTeeth", 1, cloth=SUN, more=PLUM, move=jump(26)), dash_lines(80, 210), cap("வந்துட்டேன்!", move="pop"))
S(p, "f-paakalaam", "man with crossed arms who says all right, let us see", "சரி, பாக்கலாம்", "🙂 👌", "ok okay see later maybe sari seri paakalam", 2.2,
  person("ArmsCrossed", "Pomp", "Driven", 2, dark=PINE, beard="Handlebars", nod=beat(0, 12, 2)), cap("சரி, பாக்கலாம்"))
S(p, "f-nandri", "man who thanks with a hand on his heart", "நன்றி", "🙏 ❤️", "thanks thank you nandri grateful", 2.2,
  person("Explaining", "Turban", "Contempt", 1, cloth=SEA, more=RED, beard="Full", move=dict(turn=bow)), hearts((430, 110, 32), (86, 170, 22)), cap("நன்றி", size=110, fill=GOLD))
S(p, "f-super", "young man who is full of joy", "சூப்பர்!", "🤩 👏", "super great wow nice semma good", 1.2,
  put(burst(208, SUN, 18, .8), 256, 206), person("StripedShirt", "ShortVolumed", "SmileBig", 2, cloth=RED, tilt=swing(5, 2), move=jump(16)), cap("சூப்பர்!", fill=GOLD, move="beat"))
S(p, "f-aiyo", "woman who is shocked", "அய்யோ!", "😱 😨", "oh no shock aiyo ayyo fear scared", 1.0,
  person("Shirt", "LongCurly", "Hectic", 1, cloth="8FD0F5", bindi=True, move=shake(4, 10)), sign("!", 88, 120, 120, RED), sign("!", 432, 130, 120, RED, -1), cap("அய்யோ!", fill="FF8F7A", move="shake"))
S(p, "f-thookkam", "man who can hardly keep his eyes open", "தூக்கம் வருது", "😴 🥱", "sleep sleepy tired thookkam night bed", 3.0,
  person("Hoodie", "ShortMessy", "Tired", 2, cloth=NIGHT, more="8F8EE0", turns=("Contempt", half), tilt=[(0, 0), (.5, 9), (.6, 0), (1, 0)]), put(zzz(0, 0), 390, 150), cap("தூக்கம் வருது"))
S(p, "f-konjam-iru", "woman with a finger up who asks for a moment", "கொஞ்சம் இரு", "☝️ ⏳", "wait moment minute konjam iru hold", 1.8,
  person("PointingUp", "Medium", "Explaining", 1, dark=PLUM, more="F6C6E8", bindi=True, turns=("Smile", talk), move=rock(2)), cap("கொஞ்சம் இரு"))
S(p, "f-enna-aachu", "man who is worried and asks what happened", "என்ன ஆச்சு?", "😟 ❓", "what happened worried enna aachu problem", 2.0,
  person("ButtonShirt", "Short", "Concerned", 3, cloth="DCE8F2", beard="Painters", tilt=swing(4)), sign("?", 92, 130, 130), sign("?", 428, 110, 104, SKY, -1), cap("என்ன ஆச்சு?"))
S(p, "f-kavalai", "woman who comforts", "கவலைப்படாதே", "🤗 💛", "dont worry comfort kavalai relax fine", 2.4,
  person("Sweater", "MediumBangsFilled", "Calm", 2, cloth="F4C95D", more=RED, tilt=swing(3)), hearts((92, 150, 28), c=SUN), cap("கவலைப்படாதே"))
S(p, "f-vaazhthukal", "man who congratulates while snips of cloth fall", "வாழ்த்துகள்!", "🎉 🥳", "congratulations congrats wishes vaazhthukkal celebrate party", 2.0,
  person("BlazerBlackTee", "Pomp", "SmileTeeth", 2, cloth=RED, beard="MoustacheThin", move=jump(14)), put(confetti(16), 256, 220), cap("வாழ்த்துகள்!", fill=GOLD))
S(p, "f-appuram", "young woman with a cup who wants to hear more", "அப்புறம்?", "☕ 😏", "then next more gossip appuram tell tea", 2.0,
  person("Coffee", "LongBangs", "Cheeky", 1, cloth=SEA, more=SUN, nod=beat(0, 9, 2)), put(steam(322, 312), 0, 0), cap("அப்புறம்?"))
S(p, "f-podhum", "man who has had enough", "போதும்!", "😤 ✋", "enough stop podhum angry", 1.2,
  person("PocketShirt", "GrayShort", "VeryAngry", 2, dark=WINE, more=SUN, move=shake(3, 8)), cap("போதும்!", fill="FF8F7A", move="shake"))
S(p, "f-iravu", "woman who sleeps under the moon", "இனிய இரவு", "🌙 😴", "good night sleep iravu bye dreams", 3.0,
  G(put(moon(56), 424, 96), turn=swing(4), at=(424, 96)), sparkle(82, 100, 20), sparkle(120, 190, 13, late=.4), person("SweaterDots", "Long", "Contempt", 1, dark="3D3F7A", more="B9B8F5", bindi=True, move=breathe()), cap("இனிய இரவு", fill="C9C8FF"))

# ---------------------------------------------------------------- Tamil in Latin letters
p = "f-tanglish"
S(p, "f-enna-idhu", "man who does not believe what he sees", "Enna idhu?", "🤨 😮", "what is this enna idhu shock doubt", 1.8,
  person("Whatever", "ShortVolumed", "Suspicious", 2, dark=NAVY, tilt=swing(4)), sign("?", 256, 40, 80), cap("Enna idhu?"))
S(p, "f-semma", "young woman with heart eyes", "Semma!", "😍 🔥", "super great wow semma love awesome", 1.4,
  person("Thunder", "BunFancy", "LoveGrinTeeth", 2, dark=PLUM, more=GOLD, move=jump(18)), G(put(fire(.8), 92, 250), y=small(4)), G(put(fire(.8), 424, 250), y=small(4)), cap("Semma!", size=110, fill=GOLD, move="beat"))
S(p, "f-vaanga", "woman who welcomes with folded hands", "Vaanga, vaanga!", "🙏 🏠", "welcome come in hello vaanga home", 2.0,
  person("Turtleneck", "Bun", "SmileTeeth", 2, dark=LEAF, bindi=True, flowers=True, over=[namaste(262, 350, 2, LEAF, .8)], move=dict(turn=bow)), cap("Vaanga, vaanga!", fill=GOLD))
S(p, "f-polaam", "man with sunglasses who is ready to go", "Seri, polaam!", "😎 🚗", "lets go ready ok polaam start travel", 1.6,
  person("ShirtCoat", "Pomp", "Smile", 2, cloth=SUN, glasses="SunglassWayfarer", blush=False, beard="MoustacheThin", move=rock(4, 2)), dash_lines(86, 200), cap("Seri, polaam!"))
S(p, "f-naalaikku", "young man who puts it off until tomorrow", "Naalaikku!", "📅 😅", "tomorrow later naalaikku postpone lazy", 2.2,
  person("OneLegUpBW", "ShortCurly", "Cheeky", 3, dark=NAVY, more=SUN, kind="sitting", k=.34, move=breathe()), cap("Naalaikku!"))
S(p, "f-romba-thanks", "young woman who is very thankful", "Romba thanks!", "🙏 🥰", "thanks thank you romba nandri", 2.0,
  person("Explaining", "MediumBangsFilled", "Cute", 1, cloth=ROSE, bindi=True, move=dict(turn=bow)), hearts((92, 120, 30), (428, 150, 24)), cap("Romba thanks!"))
S(p, "f-aama", "man who nods", "Aama, aama!", "🙂 👍", "yes aama right true agree correct", 1.2,
  person("PoloSweater", "Short", "SmileTeeth", 3, dark=PINE, more="BFD8CC", beard="Painters", nod=beat(0, 16, 2)), cap("Aama, aama!"))
S(p, "f-chance-illa", "man who cannot believe how good it is", "Chance illa!", "🤯 🤩", "unbelievable wow chance illa amazing super", 1.4,
  put(burst(208, SKY, 18, .8), 256, 206), person("SportyShirt", "FlatTop", "Awe", 3, dark=RED, more=WHITE, tilt=swing(5, 2)), cap("Chance illa!", fill=GOLD, move="pop"))
S(p, "f-summa", "young woman who says it was for no reason", "Summa dhaan", "🤷 😌", "just like that nothing summa simply shrug", 2.0,
  person("Whatever", "Long", "Cheeky", 1, dark=VIOLET, move=dict(y=beat(0, -10))), cap("Summa dhaan"))
S(p, "f-tea", "man with a cup who asks for company over tea", "Tea kudikkalaama?", "☕ 🙂", "tea chai drink break kudikka invite", 2.0,
  person("Coffee", "GrayShort", "Smile", 2, cloth="DCE8F2", more=RED, beard="Painters", turns=("Explaining", talk)), put(steam(322, 312), 0, 0), cap("Tea kudikkalaama?"))
S(p, "f-kovam", "woman who is getting angry", "Kovam varudhu!", "😡 💢", "angry kovam mad rage", 1.0,
  person("ArmsCrossed", "Medium", "VeryAngry", 1, dark=RED, bindi=True, blush=True, move=shake(3, 10)), sign("!", 90, 120, 110, RED), put(steam(420, 120), 0, 0), cap("Kovam varudhu!", fill="FF8F7A", move="shake"))
S(p, "f-miss", "young man who misses somebody", "Miss panren", "🥺 💔", "miss you missing sad love alone", 2.6,
  person("ClosedLegWB", "ShortMessy", "Solemn", 2, cloth=SKY, kind="sitting", k=.34, move=breathe()), hearts((400, 110, 34), c="8FD0F5"), cap("Miss panren"))
S(p, "f-theriyum", "woman with glasses who knows", "Enakku theriyum!", "🤓 ☝️", "know i know theriyum smart sure", 1.8,
  person("PointingUp", "BunCurly", "Smile", 2, dark=SEA, more="BFEDE5", glasses="GlassRound", blush=False, bindi=True, nod=beat(0, 8, 2)), cap("Enakku theriyum!"))
S(p, "f-busy", "young man who plays and says he is busy", "Konjam busy", "🎮 😬", "busy game gaming playing work later", 1.2,
  person("Gaming", "ShavedSides", "Driven", 1, cloth=LEAF, tilt=swing(3, 2), move=shake(2, 8)), cap("Konjam busy"))
S(p, "f-vera-level", "man who is beside himself with joy", "Vera level!", "🔥 🚀", "vera level next great super awesome", 1.4,
  person("StripedShirt", "ShavedWavy", "SmileBig", 2, cloth=SUN, move=jump(24)), G(put(rocket(), 424, 150, .7), y=beat(10, -24)), G(put(fire(.8), 90, 250), y=small(4)), cap("Vera level!", fill=GOLD, move="beat"))
S(p, "f-thoongu", "grandmother who sends you to bed", "Poi thoongu!", "😴 👉", "sleep go to bed night thoongu late", 2.0,
  person("DotJacket", "GrayMedium", "Serious", 2, cloth=PLUM, bindi=True, turns=("Explaining", talk), move=rock(2)), put(moon(44), 96, 100), cap("Poi thoongu!"))

# ---------------------------------------------------------------- Hindi
p = "f-hindi"
S(p, "f-namaste", "man who greets with folded hands", "नमस्ते", "🙏 😊", "hello hi namaste greeting welcome", 2.4,
  person("Turtleneck", "Turban", "Calm", 1, dark=SKY, scarf=SUN, beard="FullMedium", over=[namaste(262, 350, 1, SKY, .8)], move=dict(turn=bow)), cap("नमस्ते", size=110, fill=GOLD))
S(p, "f-kya-hua", "woman who asks what happened", "क्या हुआ?", "😟 ❓", "what happened kya hua problem worried", 2.0,
  person("Shirt", "Long", "Concerned", 1, cloth=SUN, bindi=True, tilt=swing(4)), sign("?", 88, 130, 120), cap("क्या हुआ?", size=100))
S(p, "f-chalo", "young woman who points the way", "चलो चलें!", "👉 🚶", "lets go chalo chalein start travel", 1.4,
  person("DotJacket", "BunCurly", "SmileTeeth", 2, cloth=SEA, move=rock(5, 2)), dash_lines(92, 200), cap("चलो चलें!", move="pop"))
S(p, "f-badhiya", "man who is delighted", "बहुत बढ़िया!", "👏 🤩", "very good great badhiya super nice", 1.4,
  put(burst(208, LEAF, 18, .8), 256, 206), person("ButtonShirt", "ShortVolumed", "SmileBig", 1, cloth=WHITE, beard="Handlebars", tilt=swing(4, 2)), cap("बहुत बढ़िया!", fill=GOLD, move="beat"))
S(p, "f-shukriya", "woman who thanks with a hand on her heart", "शुक्रिया", "🙏 ❤️", "thanks thank you shukriya dhanyavaad", 2.2,
  person("Explaining", "Long", "Calm", 1, cloth=SEA, bindi=True, move=dict(turn=bow)), hearts((430, 120, 30)), cap("शुक्रिया", size=108))
S(p, "f-do-minute", "man with a finger up who needs two minutes", "दो मिनट!", "⏳ ✌️", "two minutes wait do minute moment later", 1.6,
  person("PointingUp", "Short", "Hectic", 2, dark=NAVY, more="A9C7E0", tilt=swing(3), move=shake(2, 8)), G(put(clock(50), 92, 150), turn=swing(9, 2), at=(92, 150)), cap("दो मिनट!", size=104))
S(p, "f-khana", "grandmother who asks whether you have eaten", "खाना खाया?", "🍛 😋", "food eat ate khana khaya lunch dinner hungry", 2.0,
  person("Explaining", "GrayMedium", "Explaining", 1, cloth=PLUM, bindi=True, turns=("Smile", talk)), G(put(bowl(inside="E8B04A"), 422, 330, .9), y=small(5)), put(steam(422, 290), 0, 0), cap("खाना खाया?", size=100))
S(p, "f-kahan-ho", "young man with a phone who asks where you are", "कहाँ हो?", "📍 📱", "where are you kahan ho location", 1.8,
  person("Device", "ShortCurly", "Suspicious", 2, cloth=RED, more=WHITE, turns=("Explaining", talk)), G(put(pin(SKY), 92, 130, .9), y=hops(20, 2)), cap("कहाँ हो?", size=104))
S(p, "f-arre-wah", "man who is pleasantly surprised", "अरे वाह!", "😮 🤩", "wow arre wah amazing surprise great", 1.4,
  person("BlazerBlackTee", "Pomp", "Awe", 2, cloth=LEAF, move=jump(20)), sparkle(92, 120, 26), sparkle(428, 110, 22, late=.4), cap("अरे वाह!", size=108, fill=GOLD, move="pop"))
S(p, "f-koi-baat", "woman who says it does not matter", "कोई बात नहीं", "🙂 🤗", "no problem never mind koi baat nahi fine ok", 2.2,
  person("Sweater", "MediumBangsFilled", "Calm", 1, cloth=ROSE, more=WHITE, tilt=swing(4)), cap("कोई बात नहीं"))
S(p, "f-sach-mein", "young woman who asks whether that is true", "सच में?", "😲 🤔", "really true sach mein doubt seriously", 1.8,
  person("PocketShirt", "BunFancy", "Suspicious", 2, dark=VIOLET, more=GOLD, tilt=swing(5)), sign("?", 256, 36, 76), cap("सच में?", size=108))
S(p, "f-neend", "man who falls asleep while standing", "नींद आ रही है", "😴 🥱", "sleepy sleep neend tired night", 3.0,
  person("Shirt", "ShortMessy", "Tired", 1, cloth="B9C6D2", turns=("Contempt", half), tilt=[(0, 0), (.5, 9), (.6, 0), (1, 0)]), put(zzz(0, 0), 390, 150), cap("नींद आ रही है"))
S(p, "f-yaad", "young woman who misses somebody", "याद आ रही है", "🥺 💭", "miss you missing yaad sad love", 2.6,
  person("ClosedLegBW", "Long", "Solemn", 2, dark=WINE, more=SKY, kind="sitting", k=.34, move=breathe()), hearts((400, 110, 34), c=ROSE), cap("याद आ रही है"))
S(p, "f-chai", "man with a cup who suggests tea", "चाय हो जाए?", "☕ 🙂", "tea chai drink break", 2.0,
  person("Coffee", "Short", "Cheeky", 2, cloth=SUN, more=WHITE, beard="Painters", nod=beat(0, 8, 2)), put(steam(322, 312), 0, 0), cap("चाय हो जाए?"))
S(p, "f-badhai", "woman who congratulates while snips of cloth fall", "बधाई हो!", "🎉 🥳", "congratulations congrats badhai wishes party", 2.0,
  person("Dress", "Bun", "SmileTeeth", 1, dark=RED, more=GOLD, bindi=True, flowers=True, move=jump(14)), put(confetti(16), 256, 220), cap("बधाई हो!", size=104, fill=GOLD))
S(p, "f-shubh-ratri", "man who sleeps under the moon", "शुभ रात्रि", "🌙 😴", "good night shubh ratri sleep bye dreams", 3.0,
  G(put(moon(56), 424, 96), turn=swing(4), at=(424, 96)), sparkle(82, 100, 20), sparkle(118, 190, 13, late=.4), person("SweaterDots", "ShortCurly", "Contempt", 2, dark="3D3F7A", more="B9B8F5", move=breathe()), cap("शुभ रात्रि", size=104, fill="C9C8FF"))

# ---------------------------------------------------------------- English
p = "f-english"
S(p, "f-on-my-way", "woman on her way", "On my way!", "🏃 🚕", "coming on my way travel start varen", 1.4,
  person("BlazerBlackTee", "Medium", "SmileTeeth", 1, cloth=SEA, move=rock(5, 2)), dash_lines(84, 170, 4), cap("On my way!", move="pop"))
S(p, "f-good-morning", "man with a cup before the sun", "Good morning", "🌞 ☕", "good morning kaalai suprabhat hello", 2.4,
  G(put(rays(12, 84, 116), 412, 110), at=(412, 110), turn=[(0, 0), (1, 30, "-")]), put(P(ellipse(0, 0, 66), GOLD, INK, 9, rim=True), 412, 110), person("Coffee", "ShortMessy", "Calm", 1, cloth="DCE8F2", more=RED, move=breathe()), put(steam(322, 312), 0, 0), cap("Good morning", fill=GOLD))
S(p, "f-thank-you", "man who thanks with a hand on his heart", "Thank you!", "🙏 😊", "thanks thank you nandri shukriya", 2.0,
  person("Explaining", "Pomp", "Smile", 3, cloth=SKY, move=dict(turn=bow)), hearts((430, 120, 30)), cap("Thank you!"))
S(p, "f-proud", "grandfather who is proud", "So proud of you", "🥹 👏", "proud well done bravo happy", 2.2,
  person("ShirtCoat", "GrayShort", "EatingHappy", 2, cloth=PLUM, beard="Painters", nod=beat(0, 8, 2)), hearts((92, 130, 28)), sparkle(430, 120, 26), cap("So proud of you", fill=GOLD))
S(p, "f-sorry", "young man who is sorry", "Sorry…", "🥺 🙇", "sorry apology mannichidu maaf forgive", 2.4,
  person("Hoodie", "ShortMessy", "Solemn", 1, cloth="8FA9C2", more="6E8AA6", tilt=[(0, 0), (.35, 11), (.7, 11), (1, 0)]), cap("Sorry…", size=108))
S(p, "f-wait-what", "woman who cannot believe her ears", "Wait, what?", "😳 🤯", "wait what shock surprise confused", 1.6,
  person("StripedShirt", "MediumShort", "Awe", 1, cloth=ROSE, tilt=[(0, 0), (.1, -9), (.6, -9), (.8, 0), (1, 0)]), sign("?", 428, 110, 110, SKY), cap("Wait, what?"))
S(p, "f-love-it", "young woman with heart eyes", "Love it!", "😍 ❤️", "love like kadhal pyaar super", 1.4,
  person("Thunder", "LongBangs", "LoveGrin", 2, dark=RED, more=GOLD, tilt=swing(5, 2)), hearts((86, 130, 32), (430, 160, 26)), cap("Love it!", size=108, move="beat"))
S(p, "f-no-way", "man who says no way", "No way!", "🙅 😤", "no never nahi illa refuse", 1.4,
  person("ArmsCrossed", "FlatTop", "Contempt", 3, dark=NAVY, tilt=swing(8, 2)), cap("No way!", size=108, fill="FF8F7A"))
S(p, "f-call-me", "man with a phone who waits for a call", "Call me!", "📞 📱", "call phone ring me", 1.6,
  person("Device", "HatHip", "Smile", 1, cloth=LEAF, more=GOLD), sign("!", 92, 130, 110), cap("Call me!", size=108, move="pop"))
S(p, "f-take-care", "grandmother who tells you to take care", "Take care", "🤗 💛", "take care bye health goodbye", 2.4,
  person("Sweater", "GrayBun", "Calm", 1, cloth=SKY, more=WHITE, tilt=swing(3)), hearts((92, 140, 30), c=GOLD), cap("Take care"))
S(p, "f-well-done", "woman who is delighted for you", "Well done!", "👏 🏆", "well done bravo good job great shabash", 1.4,
  person("DotJacket", "LongCurly", "SmileTeeth", 2, cloth=ROSE, move=jump(16)), G(put(trophy(), 92, 170, .75), turn=swing(6), at=(92, 170)), cap("Well done!", fill=GOLD, move="beat"))
S(p, "f-all-good", "man with sunglasses for whom all is well", "All good", "😎 👌", "all good fine ok relax cool", 2.2,
  person("PocketShirt", "ShortVolumed", "Smile", 2, dark=SEA, more=GOLD, glasses="SunglassWayfarer", blush=False, nod=beat(0, 8, 2)), cap("All good", size=108))
S(p, "f-not-today", "young woman who does not feel like it", "Not today", "😒 🙅", "not today no tired later lazy", 2.4,
  person("CrossedLegs", "MediumStraight", "Blank", 1, cloth=PLUM, kind="sitting", at=(256, 150), k=.28, blush=False, move=breathe()), cap("Not today"))
S(p, "f-miss-you", "man who misses you", "Miss you", "🥺 💙", "miss you missing sad love yaad", 2.6,
  person("Shirt", "Short", "Solemn", 2, cloth=SKY, beard="Chin", tilt=[(0, 0), (.5, 7), (1, 0)]), hearts((430, 130, 32), c="8FD0F5"), cap("Miss you", size=108))
S(p, "f-laughing", "man who cannot stop laughing", "Can't stop laughing", "😂 🤣", "laugh lol haha funny sirippu hasi", 1.0,
  person("Hoodie", "Beanie", "SmileLol", 2, cloth=SUN, more=RED, tilt=shiver(4, 6), move=dict(sy=beat(1, .96, 3))), cap("Can't stop laughing", fill=GOLD))
S(p, "f-good-night", "young woman who sleeps under the moon", "Good night", "🌙 😴", "good night sleep iravu ratri bye", 3.0,
  G(put(moon(56), 424, 96), turn=swing(4), at=(424, 96)), sparkle(82, 100, 20), sparkle(118, 190, 13, late=.4), person("SweaterDots", "MediumBangsFilled", "Contempt", 1, dark="3D3F7A", more="B9B8F5", move=breathe()), cap("Good night", fill="C9C8FF"))

# ---------------------------------------------------------------- at home
p = "f-home"
S(p, "f-amma-calling", "young man whose mother is calling", "Amma is calling!", "📱 😅", "mother mom amma maa calling phone", 1.2,
  person("Device", "ShortMessy", "Hectic", 1, cloth=SUN, more=RED, move=shake(3, 8)), cap("Amma is calling!", move="shake"))
S(p, "f-samaiyal", "young man who loves his mother's cooking", "அம்மா சமையல்!", "😋 🍛", "mother cooking food amma samaiyal home tasty", 1.8,
  person("Shirt", "Short", "LoveGrin", 2, cloth=LEAF, tilt=swing(4)), G(put(pot(), 416, 320, .8), y=small(4)), put(steam(416, 270), 0, 0), cap("அம்மா சமையல்!", fill=GOLD))
S(p, "f-tea-ready", "woman who brings tea", "Tea ready!", "☕ 🍪", "tea ready chai coffee drink", 1.8,
  person("Coffee", "Bun", "SmileTeeth", 2, cloth=ROSE, more=WHITE, bindi=True, flowers=True, nod=beat(0, 7, 2)), put(steam(322, 312), 0, 0), cap("Tea ready!"))
S(p, "f-veettukku", "mother who calls you home", "வீட்டுக்கு வா", "🏠 👋", "come home veetukku vaa house", 2.0,
  G(put(house(), 408, 180, .75)), person("Explaining", "Bun", "Explaining", 1, cloth=SEA, bindi=True, turns=("Smile", talk)), cap("வீட்டுக்கு வா"))
S(p, "f-ghar-kab", "father who asks when you come home", "घर कब आओगे?", "🏠 ⏰", "when home ghar kab aaoge late house", 2.0,
  person("PocketShirt", "Short", "Suspicious", 2, dark=PINE, more=GOLD, beard="Painters", move=rock(2)), put(clock(50), 92, 130), cap("घर कब आओगे?"))
S(p, "f-reached", "young woman who has arrived safely", "Reached safely", "🏠 👍", "reached safe home arrived", 2.0,
  person("Hoodie", "BunCurly", "Calm", 2, cloth=SKY, more=GOLD, move=breathe()), G(put(tick(), 424, 120, .9), at=(424, 120), k=[(0, 1), (.12, 1.25), (.3, 1), (1, 1)]), cap("Reached safely"))
S(p, "f-veetla", "man who sits at home at his ease", "Veetla irukken", "🏠 😌", "at home veetla house relax", 2.6,
  person("OneLegUpBW", "Pomp", "Contempt", 1, dark=SEA, more=NIGHT, kind="sitting", k=.34, move=breathe()), cap("Veetla irukken"))
S(p, "f-ghar-ka-khana", "man who enjoys food from home", "घर का खाना", "🍛 😋", "home food ghar khana dal rice tasty", 1.8,
  person("ButtonShirt", "Turban", "EatingHappy", 1, cloth=SKY, more=RED, beard="Full", nod=beat(0, 8, 2)), G(put(bowl(inside="E8B04A"), 422, 330, .9), y=small(5)), put(steam(422, 290), 0, 0), cap("घर का खाना", fill=GOLD))
S(p, "f-current", "woman in the dark, for the power is gone", "Current pochu!", "🔌 😩", "power cut current dark electricity light", 2.0,
  person("Dress", "Long", "Fear", 2, dark="3A3A4A", more="6D6D80", blush=False), G(put(lamp(.8), 420, 330), y=small(3)), cap("Current pochu!", fill=GOLD))
S(p, "f-birthday", "young man who wishes a happy birthday", "Happy birthday!", "🎂 🎈", "birthday wishes pirandhanaal janmadin cake party", 2.0,
  G(put(balloon(RED), 84, 130, .8), y=small(12, 1)), G(put(balloon(SKY), 434, 120, .8), y=beat(-10, 0)), person("StripedShirt", "ShavedSides", "SmileTeeth", 1, cloth=SUN, move=jump(12)), put(cake(), 256, 408, .8), cap("Happy birthday!", fill=GOLD))
S(p, "f-enna-samayal", "man who asks what is being cooked", "Enna samayal?", "🍲 😋", "whats cooking food samayal menu hungry", 1.8,
  person("ShirtFilled", "ShortCurly", "Cheeky", 3, dark=RED, turns=("Explaining", talk)), G(put(ladle(), 424, 280, 1.3), at=(424, 330), turn=swing(12, 2)), cap("Enna samayal?"))
S(p, "f-dawa", "woman who asks whether you took your medicine", "दवा ली?", "💊 🤒", "medicine tablet dawa health sick doctor", 2.0,
  person("PointingUp", "Medium", "Concerned", 1, dark=SEA, more="BFEDE5", bindi=True, turns=("Explaining", talk)), G(put([o(rrect(-46, -20, 92, 40, 20), WHITE), P(rrect(-46, -20, 46, 40, 20), RED), P(rrect(-46, -20, 92, 40, 20), None, INK, W)], 92, 130, 1, -30), y=small(8)), cap("दवा ली?", size=108))
S(p, "f-maathirai", "man who asks whether you took your tablet", "மாத்திரை போட்டியா?", "💊 🤒", "medicine tablet maathirai health sick doctor", 2.0,
  person("Paper", "GrayShort", "Concerned", 2, dark=NAVY, more="A9C7E0", glasses="GlassRound", blush=False, turns=("Explaining", talk)), cap("மாத்திரை போட்டியா?"))
S(p, "f-rest", "woman who tells you to rest", "Take rest", "🛌 💛", "rest relax sick sleep get well", 2.4,
  person("Sweater", "Hijab", "Calm", 1, cloth="F4C95D", more=WHITE, scarf=ROSE, dark=WINE, tilt=swing(3)), hearts((92, 150, 28)), cap("Take rest"))
S(p, "f-family", "grandfather and a girl", "Family time", "👨‍👩‍👧 🏠", "family together home kudumbam parivaar", 2.0,
  person("Shirt", "BunFancy", "SmileTeeth", 1, cloth=ROSE, more=SUN, at=(362, 290), k=.34, tilt=swing(5)), person("Sweater", "GrayShort", "Smile", 2, cloth=SEA, more=WHITE, beard="Painters", at=(170, 240), k=.42, move=breathe()), hearts((300, 70, 30)), cap("Family time", fill=GOLD))
S(p, "f-saapida-vaa", "mother who calls you to eat", "சாப்பிட வா!", "🍽️ 😋", "come eat food saapida lunch dinner", 1.6,
  person("DotJacket", "MediumBangsFilled", "Explaining", 2, cloth=RED, bindi=True, turns=("SmileTeeth", talk), move=rock(3)), G(put(bowl(), 92, 330, .9), y=small(5)), put(steam(92, 290), 0, 0), cap("சாப்பிட வா!", fill=GOLD))

# ---------------------------------------------------------------- work and college
p = "f-work"
S(p, "f-meeting", "man in a meeting", "In a meeting", "💼 🤫", "meeting busy office work call later", 2.4,
  person("Geek", "Short", "Serious", 2, cloth="DCE8F2", glasses="GlassRoundThick", blush=False, turns=("Contempt", half)), cap("In a meeting"))
S(p, "f-deadline", "woman whose work is due today", "Deadline today!", "⏰ 😱", "deadline late work hurry office", 1.0,
  person("Paper", "BunCurly", "Hectic", 1, dark=WINE, more="E9B8BF", move=shake(4, 10)), put(clock(54), 92, 130), cap("Deadline today!", fill="FF8F7A", move="shake"))
S(p, "f-on-it", "young woman who is on it", "On it!", "💻 💪", "on it doing working start ok", 1.4,
  person("Geek", "BunFancy", "Driven", 1, cloth=SUN, more=RED, move=dict(y=beat(0, -6, 2))), cap("On it!", size=116, move="pop"))
S(p, "f-leave", "man who needs a day off", "Leave venum!", "🏖️ 😩", "leave holiday off venum tired work", 2.0,
  person("ButtonShirt", "ShortMessy", "Tired", 2, cloth=SKY, over=[], tilt=swing(4)), cap("Leave venum!"))
S(p, "f-chhutti", "young man who is glad of the holiday", "छुट्टी है!", "🏖️ 🎉", "holiday chhutti leave off weekend", 1.4,
  person("StripedShirt", "Pomp", "SmileBig", 1, cloth=SKY, glasses="SunglassClubmaster", blush=False, move=jump(26)), put(confetti(12), 256, 210), cap("छुट्टी है!", size=108, fill=GOLD, move="beat"))
S(p, "f-exam-over", "young woman whose exams are over", "Exam mudinjadhu!", "📚 🥳", "exam over finished mudinjadhu result college", 1.4,
  person("Thunder", "LongCurly", "SmileBig", 2, dark=SEA, more=GOLD, move=jump(24)), G(put(paper(), 92, 160, .6), y=beat(0, -40), turn=swing(20), at=(92, 160)), G(put(paper(), 430, 150, .6), y=beat(-40, 0), turn=swing(20, first=-1), at=(430, 150)), cap("Exam mudinjadhu!", fill=GOLD))
S(p, "f-padikkiren", "young man who is learning", "Padikkiren", "📖 🤓", "study studying read exam padikkiren book", 2.6,
  person("Paper", "ShortCurly", "Contempt", 3, dark=PINE, more="BFD8CC", glasses="GlassRound", blush=False, nod=beat(0, 6)), put(books(), 424, 340, .7), cap("Padikkiren"))
S(p, "f-kaam", "man whose work is done", "काम हो गया!", "✅ 😌", "work done finished kaam ho gaya complete", 1.6,
  person("PoloSweater", "Short", "Calm", 1, dark=SEA, more="BFEDE5", beard="Handlebars", nod=beat(0, 8, 2)), G(put(tick(), 424, 120, .95), at=(424, 120), k=[(0, 1), (.12, 1.25), (.3, 1), (1, 1)]), cap("काम हो गया!", fill=GOLD))
S(p, "f-velai", "woman at a computer who has work", "வேலை இருக்கு", "💻 😓", "work busy velai office job", 2.0,
  person("Geek", "Medium", "Blank", 2, cloth=ROSE, bindi=True, move=dict(y=beat(0, -5, 3))), cap("வேலை இருக்கு"))
S(p, "f-send-file", "man who waits for a file", "Send me the file", "📎 📄", "send file document pdf mail work", 1.8,
  person("DotJacket", "HatHip", "Serious", 1, cloth=SKY, turns=("Explaining", talk)), G(put(paper(), 92, 180, .7), y=small(10)), cap("Send me the file"))
S(p, "f-friday", "young man who is glad that it is Friday", "Friday!", "🕺 🎉", "friday weekend party velli shukravaar", 1.2,
  put(burst(208, PLUM, 18, .8), 256, 206), person("ShirtCoat", "ShavedWavy", "SmileTeeth", 2, cloth=SUN, tilt=swing(8, 2), move=jump(18)), cap("Friday!", size=112, fill=GOLD, move="beat"))
S(p, "f-monday", "woman who is not ready for Monday", "Monday…", "😩 ☕", "monday tired work morning bored", 2.8,
  person("Coffee", "MediumStraight", "Tired", 1, cloth="8FA9C2", more=WHITE, blush=False, tilt=[(0, 0), (.5, 8), (1, 0)]), put(steam(322, 312), 0, 0), cap("Monday…", size=108))
S(p, "f-office", "woman at work with a computer", "ऑफिस में हूँ", "🏢 💻", "office work busy at", 2.2,
  person("Geek", "Hijab", "Smile", 2, cloth=SEA, scarf=SUN, dark=WINE, move=breathe()), cap("ऑफिस में हूँ"))
S(p, "f-traffic", "man who is stuck in traffic", "Traffic la irukken", "🚗 😤", "traffic stuck late road jam", 1.8,
  person("BlazerBlackTee", "ShortVolumed", "Angry", 2, cloth=SKY, at=(256, 200), k=.4, tilt=swing(3)), G(put(bus(), 110, 350, .62), x=beat(0, 6, 3)), G(put(auto(), 400, 350, .62), x=beat(0, -6, 3)), cap("Traffic la irukken"))
S(p, "f-all-the-best", "teacher who wishes you luck", "All the best!", "🤞 🍀", "luck all the best exam wishes vaazhthukkal shubhkamna", 1.8,
  person("PointingUp", "Bun", "SmileTeeth", 2, dark=RED, more=GOLD, bindi=True, flowers=True, glasses="GlassButterflyOutline", blush=False, nod=beat(0, 8, 2)), sparkle(90, 130, 26), cap("All the best!", fill=GOLD))
S(p, "f-salary", "man whose pay has come", "சம்பளம் வந்துச்சு!", "💸 🤑", "salary money pay sambalam panam", 1.4,
  person("BlazerBlackTee", "Pomp", "LoveGrinTeeth", 2, cloth=LEAF, beard="MoustacheThin", move=jump(20)), G(put(money(), 88, 170, .8), y=beat(0, -26), turn=swing(14), at=(88, 170)), G(put(money(), 430, 150, .8), y=beat(-26, 0), turn=swing(14, first=-1), at=(430, 150)), cap("சம்பளம் வந்துச்சு!", fill=GOLD))

# ---------------------------------------------------------------- doodles, on the go
p = "f-go"
for id, art, colour, means, text, faces, find, secs, move, kw in (
    ("varen", "running", SUN, "woman who comes running", "Varen, varen!", "🏃 💨", "coming varen on my way run", 1.0, dict(y=hops(18, 2), turn=swing(3)), dict(move="pop")),
    ("late", "sprinting", RED, "woman who runs because she is late", "Late aachu!", "⏰ 🏃", "late hurry run aachu", .9, dict(y=hops(14, 2), turn=swing(4)), dict(fill="FF8F7A")),
    ("bhaago", "rolling", PLUM, "woman who runs away", "भागो!", "🏃 😱", "run escape bhago quick", .9, dict(y=hops(16, 2), turn=swing(4)), dict(size=112, fill="FF8F7A")),
    ("jaldi", "sleek", SEA, "man who hurries", "जल्दी करो!", "⏩ 🏃", "hurry fast quick jaldi seekiram", .9, dict(x=beat(0, 14, 2), turn=swing(2, 2)), dict(move="shake")),
    ("lets-go", "dog-jump", SKY, "man and dog who run off", "Let's go!", "🐕 🏃", "lets go start polaam chalo dog", 1.2, dict(y=hops(20, 1), turn=swing(3)), dict(fill=GOLD)),
    ("walk", "strolling", LEAF, "man on a walk", "Walk polaama?", "🚶 🌳", "walk stroll polaama evening", 1.6, rock(4, 2), {}),
    ("party", "dancing", PLUM, "man who dances", "Party!", "🕺 🎉", "party dance celebrate kondattam", 1.0, rock(7, 2), dict(size=116, fill=GOLD, move="beat")),
    ("aadalaam", "moshing", ROSE, "woman who dances so that her hair flies", "ஆடலாம் வா!", "💃 🎶", "dance aadu come party music", 1.0, dict(turn=swing(7, 2), y=hops(12, 2)), dict(fill=GOLD, move="beat")),
    ("weekend", "groovy", SUN, "man who dances into the weekend", "Weekend!", "🕺 😎", "weekend holiday saturday sunday free", 1.2, rock(6, 2), dict(fill=GOLD)),
    ("jolly", "roller-skating", SKY, "woman on roller skates", "Jolly!", "🛼 😄", "jolly fun happy skate", 1.4, dict(x=beat(-12, 12), turn=swing(4)), dict(size=112)),
    ("jaali-swing", "swinging", LEAF, "girl on a swing", "ஜாலி!", "😄 🎉", "jolly fun happy swing jaali", 2.0, dict(turn=swing(9)), dict(size=112, fill=GOLD)),
    ("easy", "ballet", ROSE, "man who leaps with ease", "Easy!", "🤸 😌", "easy simple light no problem", 1.4, dict(y=hops(22, 1), turn=swing(3)), dict(size=116)),
    ("oops", "clumsy", RED, "man who drops all his papers", "Oops!", "🙈 📄", "oops mistake sorry fall", 1.2, dict(turn=swing(6, 2)), dict(size=116, fill="FF8F7A", move="shake")),
    ("aiyo-fall", "float", SUN, "woman who falls", "Aiyo, vizhundhutten!", "😵 🤕", "fall fell aiyo down slip", 1.4, dict(y=beat(-14, 10), turn=swing(5)), {}),
    ("wheee", "jumping", SEA, "man who slides down", "Wheee!", "🎢 😆", "fun slide wow jump", 1.0, dict(y=beat(-14, 8), x=beat(-10, 8)), dict(size=112, move="beat")),
    ("mudiyala", "zombieing", NIGHT, "man who can go no further", "Ennala mudiyala", "🧟 😩", "tired cant mudiyala exhausted enough", 1.8, dict(turn=swing(5, 2)), {}),
):
    S(p, "f-" + id, means, text, faces, find, secs, doodle(art, colour, move=move), cap(text, **kw))

# ---------------------------------------------------------------- doodles, at rest
p = "f-rest"
for id, art, colour, means, text, faces, find, secs, move, kw in (
    ("good-boy", "Doggie", SUN, "man with his dog", "Good boy!", "🐶 ❤️", "dog good boy pet naai kutta", 1.8, breathe(), dict(fill=GOLD)),
    ("chellam", "petting", ROSE, "woman who strokes her dog", "என் செல்லம்", "🐶 🥰", "darling pet chellam dog love cute", 2.0, breathe(), dict(fill=GOLD)),
    ("chill", "chilling", SEA, "man who lies at his ease", "Chill pannu", "😌 🛋️", "chill relax rest calm", 2.6, breathe(), {}),
    ("coffee", "coffee", "B5683A", "man under a cup that is far too large", "Coffee please!", "☕ 😵", "coffee kaapi tired morning drink", 1.4, dict(turn=swing(5, 2)), {}),
    ("ice-cream", "ice-cream", ROSE, "man with an ice cream larger than he is", "Ice cream?", "🍦 😋", "ice cream sweet dessert kulfi", 1.4, rock(4, 2), {}),
    ("scrolling", "laying", SKY, "woman who lies there with her phone", "Just scrolling…", "📱 😶", "phone scrolling bored lazy", 2.6, breathe(), {}),
    ("thak-gaye", "levitate", PLUM, "woman who is so tired that she floats", "थक गए", "😩 😴", "tired exhausted thak gaye sleep", 2.8, dict(y=beat(-10, 12)), dict(size=108)),
    ("khayal", "loving", RED, "man who gives his heart", "अपना ख़याल रखना", "❤️ 🤗", "take care khayal love bye", 1.8, dict(sx=beat(1, 1.03, 2), sy=beat(1, 1.03, 2)), {}),
    ("amaidhi", "meditating", SUN, "woman who sits in peace", "அமைதி", "🧘 😌", "peace calm quiet yoga amaidhi shanti", 3.0, dict(y=beat(4, -12)), dict(size=108, fill="C9C8FF")),
    ("pudhusu", "plant", LEAF, "woman with a new plant", "Pudhusu!", "🪴 🌱", "new plant pudhusu garden", 1.8, rock(3), dict(fill=GOLD)),
    ("disturb", "reading-side", SEA, "woman who reads and wants to be left alone", "Do not disturb", "📖 🤫", "busy read reading quiet disturb book", 2.6, breathe(), {}),
    ("padikkanum", "reading", RED, "woman who has to learn", "Padikkanum…", "📚 😓", "study exam padikkanum read book", 2.4, breathe(), {}),
    ("selfie", "selfie", PLUM, "man who takes a picture of himself", "Selfie!", "🤳 😁", "selfie photo picture camera", 1.4, rock(4, 2), dict(size=112, move="pop")),
    ("chhutti-din", "sitting-reading", SUN, "man who reads on his day off", "छुट्टी का दिन", "📖 😌", "holiday chhutti day off relax sunday", 2.6, breathe(), {}),
    ("bore", "sitting", NIGHT, "woman who is bored", "Bore adikkudhu", "😑 🥱", "bored bore boring nothing", 2.8, breathe(), {}),
    ("parcel", "unboxing", SKY, "man who opens a parcel", "Parcel vandhuchu!", "📦 😃", "parcel delivery box gift order", 1.4, dict(y=hops(8, 2)), dict(fill=GOLD)),
):
    S(p, "f-" + id, means, text, faces, find, secs, doodle(art, colour, move=move), cap(text, **kw))
