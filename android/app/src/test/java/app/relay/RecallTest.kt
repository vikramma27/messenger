package app.relay

import app.relay.ai.Recall
import app.relay.ai.Recall.Line
import app.relay.ai.Recall.Want
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/** The finder of the assistant: questions as people ask them, against messages as people write them. */
class RecallTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private val people = listOf("Contact", "Guest", "Host", "Player Two")
    private var n = 0L

    /** "Host: words" is written by Host in their own chat, "Me>Host: words" by this person there, "Guest@Goa trip: words" by Guest in a group. */
    private fun line(s: String, at: LocalDateTime = LocalDateTime.of(2026, 12, 3, 10, 0).plusMinutes(n)): Line {
        val head = s.substringBefore(": "); val text = s.substringAfter(": ")
        val mine = head.startsWith("Me"); val group = '@' in head
        val chat = if (group) head.substringAfter('@') else if (mine) head.substringAfter('>') else head
        return Line(n++, text, if (mine) "" else head.substringBefore('@'), chat, mine, at.atZone(zone).toInstant().toEpochMilli(), group)
    }

    private fun find(q: String, l: List<Line>): Pair<Recall.Asked, Recall.Fit?> {
        val asked = Recall.ask(q, people, LocalDate.of(2026, 12, 3))
        val fits = l.map { Recall.weigh(asked, it, zone) }
        val replies = l.mapIndexedNotNull { i, x -> if (fits[i].said == null || fits[i].whole || '?' in x.text) Recall.reply(asked, x, l.drop(i + 1).filter { it.chat == x.chat }, zone) else null }
        return asked to Recall.best(replies + fits, zone)
    }

    private class Case(val question: String, val answer: String?, val means: String?, vararg val lines: String)
    private fun all(vararg cases: Case) {
        val wrong = cases.mapNotNull { c ->
            n = 0
            val (asked, f) = find(c.question, c.lines.map { line(it) })
            if (f?.said == c.answer && (c.means == null || c.means == f?.means)) null
            else "${c.question}\n    wanted: ${c.answer} (${c.means})\n    got:    ${f?.said} (${f?.means}) whole=${f?.whole} met=${f?.met}\n    read as ${asked.want}, about ${asked.about.map { it.word }}, of ${asked.persons.map { it.word }}, own ${asked.own}"
        }
        assertTrue("${wrong.size} of ${cases.size} wrong:\n" + wrong.joinToString("\n"), wrong.isEmpty())
    }

    @Test fun birthdays() = all(
        Case("When is Host's birthday?", "14 March 1998", null, "Host: By the way, my birthday is on 14 March 1998", "Guest: My birthday is 2 May"),
        Case("what is the birth date of Host", "14 March 1998", null, "Host: By the way, my birthday is on 14 March 1998", "Guest: My birthday is 2 May"),
        Case("Host birthday", "March 14th", null, "Guest: Host's birthday is March 14th, we need a present", "Guest: Mine is on 2 May"),
        Case("Host's date of birth?", "14/3/98", "14 March 1998", "Host: DOB 14/3/98"),
        Case("When was Host born?", "14-03-1998", "14 March 1998", "Host: I was born on 14-03-1998 in the old hospital"),
        Case("host bday when", "14th March", null, "Me>Host: Your bday is on 14th March, right?", "Host: Right!"),
        Case("When is Host's birthday?", "14 March", null, "Me>Host: When is your birthday?", "Host: 14 March", "Me>Host: Thanks"),
        Case("When is Host's birthday?", "tomorrow", "4 December", "Host: It's my birthday tomorrow!"),
        Case("When is Host's birthday?", "3 December", Recall.WISHED, "Me>Host: Happy birthday! Have a great day", "Host: Thank you"),
        Case("When is Host's birthday?", null, null, "Me>Host: Belated happy birthday!", "Host: Thank you"),
        Case("When is Host's birthday?", null, null, "Guest: My birthday is 2 May", "Host: See you on 5 March"),
        Case("When is Host's birthday?", null, null, "Host: Guest's birthday is 2 May"),
        Case("When is Guest's birthday?", "2 May", null, "Host: Guest's birthday is 2 May", "Host: Mine is on 14 March"),
        Case("When is my birthday?", "7 June", null, "Me>Host: My birthday is on 7 June", "Host: My birthday is on 14 March"),
        Case("When is my mother's birthday?", "5 May", null, "Me>Host: My mother's birthday is 5 May", "Host: My mom's birthday is 9 August"),
        Case("When is Host's mother's birthday?", "9 August", null, "Me>Host: My mother's birthday is 5 May", "Host: My mom's birthday is 9 August"),
        Case("Host பிறந்தநாள் எப்போ?", "மார்ச் 14", null, "Host: என் பிறந்தநாள் மார்ச் 14", "Guest: என் பிறந்தநாள் மே 2"),
        Case("Host oda pirantha naal eppo?", "March 14", null, "Host: en pirantha naal March 14", "Guest: en birthday May 2"),
        Case("When is Host's birthday?", "15 March", null, "Host: My birthday is 14 March", "Host: Sorry, my birthday is 15 March, I mistyped"),
        Case("When is Host's birthday?", "14 March", null, "Host@Goa trip: My birthday is 14 March", "Guest@Goa trip: Mine is 2 May"),
    )

    @Test fun daysAndTimes() = all(
        Case("When is the picnic?", "Sunday at ten", "Sunday, 6 December 2026", "Host: The picnic is on Sunday at ten by the lake", "Host: The picnic basket is ready"),
        Case("When do we meet?", "5 pm on Friday", "Friday, 4 December 2026", "Host: Let's meet at 5 pm on Friday"),
        Case("What time is the train?", "7:40 pm", null, "Host: The train leaves at 7:40 pm from platform 4"),
        Case("when is the dentist appointment", "12/12", "Saturday, 12 December 2026", "Me>Guest: Dentist appointment on 12/12, please remind me"),
        Case("When is the dentist?", "Monday", "Monday, 7 December 2026", "Guest: Dentist on Monday, picnic on Sunday"),
        Case("When is the picnic?", "Sunday", "Sunday, 6 December 2026", "Guest: Dentist on Monday, picnic on Sunday"),
        Case("When is the wedding?", "tomorrow morning", "Friday, 4 December 2026", "Guest: The marriage is tomorrow morning"),
        Case("kalyanam eppo?", "naalaiku kaalaila 7 mani", "Friday, 4 December 2026", "Guest: kalyanam naalaiku kaalaila 7 mani"),
        Case("கல்யாணம் எப்போ?", "நாளைக்கு காலை 7 மணிக்கு", "Friday, 4 December 2026", "Guest: கல்யாணம் நாளைக்கு காலை 7 மணிக்கு"),
        Case("When is the exam?", "Monday, 7 December at 9.30 am", null, "Host: Exam on Monday, 7 December at 9.30 am"),
        Case("When is the meeting?", "Friday", null, "Host: The meeting is on Tuesday", "Host: The meeting moved to Friday"),
        Case("When is the picnic?", "Saturday", null, "Me>Host: When is the picnic?", "Host: Saturday, I think"),
        Case("When did Host pay the rent?", "today", "Thursday, 3 December 2026", "Host: Rent paid today"),
        Case("When is the flight?", "2026-12-20", "Sunday, 20 December 2026", "Guest: The flight is on 2026-12-20"),
        Case("When is the picnic?", null, null, "Host: Good morning", "Host: See you on Sunday"),
    )

    @Test fun places() = all(
        Case("Where is the cake?", "In the kitchen", null, "Host: The cake is in the kitchen"),
        Case("Where is the spare key?", "Under the blue pot", null, "Host: The spare key is under the blue pot"),
        Case("Where do we meet?", "At the old bridge", null, "Host: We meet at the old bridge on Sunday at ten"),
        Case("Where is the picnic?", "By the lake", null, "Host: The picnic is on Sunday at ten by the lake"),
        Case("What is Host's address?", "12, Lake Road, Green Town", null, "Host: My address is 12, Lake Road, Green Town", "Guest: My address is 4, Hill Street"),
        Case("Host address", "12, Lake Road, Green Town", null, "Me>Host: Send me your address please", "Host: 12, Lake Road, Green Town"),
        Case("சாவி எங்க?", "மேசை மேல", null, "Host: சாவி மேசை மேல இருக்கு"),
        Case("saavi enga?", "Table mela", null, "Host: saavi table mela iruku"),
        Case("Where is the umbrella?", "In the car", null, "Host: Your umbrella is in the car"),
        Case("Where is the umbrella?", "Behind the door", null, "Me>Host: Where is the umbrella?", "Host: Behind the door"),
        Case("Where is the key?", "I gave it back", null, "Me>Host: Where is the key?", "Host: I gave it back"),
    )

    @Test fun numbersAndAddresses() = all(
        Case("What is the plumber's number?", "07700 900123", null, "Host: The plumber's number is 07700 900123"),
        Case("plumber phone number", "+44 7700 900123", null, "Host: Call the plumber on +44 7700 900123, he is good"),
        Case("What is Host's phone number?", "07700 900001", null, "Host: This is my new number: 07700 900001", "Host: Plumber 07700 900123"),
        Case("Host's number?", "07700900001", null, "Me>Host: Your number please", "Host: 07700900001"),
        Case("What is Host's phone number?", null, null, "Host: Plumber 07700 900123"),
        Case("What is Host's email?", "host@example.com", null, "Host: my mail id is host@example.com"),
        Case("What is the room number?", "204", null, "Guest: We are in room 204, second floor"),
        Case("What is the PNR?", "4512345678", null, "Guest: PNR 4512345678 for the train"),
        Case("What is the link for the tickets?", "https://example.com/tickets?id=7", null, "Guest: Tickets are here: https://example.com/tickets?id=7."),
        Case("How much is the rent?", "₹12,000", null, "Host: The rent is ₹12,000 per month"),
        Case("How much is the rent?", "12000", null, "Host: rent is 12000 from 1 January"),
        Case("How much did the tickets cost?", "5k", null, "Guest: The tickets were 5k"),
        Case("vaadagai evlo?", "12000 rooba", null, "Host: vaadagai 12000 rooba"),
        Case("வாடகை எவ்வளவு?", "12000 ரூபாய்", null, "Host: வாடகை 12000 ரூபாய்"),
        Case("How many people are coming?", "12 people", null, "Host: 12 people are coming on Sunday"),
        Case("How many chairs do we need?", "six", null, "Me>Host: How many chairs do we need?", "Host: six should do"),
    )

    @Test fun thingsByTheirName() = all(
        Case("What is the wifi password?", "Sunflower22", null, "Host: The wifi password is Sunflower22"),
        Case("wifi password", "Sun=flower-22!", null, "Host: Wi-Fi password: Sun=flower-22!"),
        Case("What's the password for the wifi?", "Sunflower22", null, "Host: Sunflower22 is the wifi password"),
        Case("What is the wifi password?", "Sunflower22", null, "Host: The wifi password is Sunflower22", "Me>Host: The wifi password is not working"),
        Case("What is the wifi password?", "Sunflower22", null, "Me>Host: What is the wifi password?", "Host: Let me look", "Host: Sunflower22"),
        Case("What is Host's favourite colour?", "green", null, "Host: My favorite color is green, but I like blue too"),
        Case("Host ku pudicha colour enna?", "pachai", null, "Host: enakku pudicha colour pachai"),
        Case("What size shoes does Host wear?", "42", null, "Host: Shoes size 42"),
    )

    @Test fun whoSaidAndWhatWasSaid() = all(
        Case("Who said something about the umbrella?", "Host", null, "Host: Bring the blue umbrella", "Guest: Lunch at noon"),
        Case("Who is bringing the cake?", "Guest", null, "Guest: I will bring the cake", "Host: I bring the plates"),
        Case("What did we discuss about the plumber?", "The plumber comes on Monday morning, the kitchen tap drips", null, "Host: Hi. The plumber comes on Monday morning, the kitchen tap drips"),
        Case("What did Guest say about the boat?", "The boat needs new paint.", null, "Host: The boat is old", "Guest: Good morning. The boat needs new paint."),
        Case("plumber", "The plumber was here", null, "Host: The plumber was here"),
        Case("Goa pathi enna pesinom?", "Goa trip ku ticket book pannanum", null, "Guest: Goa trip ku ticket book pannanum"),
        Case("What did we say about the volcano?", null, null, "Host: The boat is old", "Guest: Good morning"),
    )

    /** Written afterwards, as people really type: without signs, with slips, with much around it. */
    @Test fun asPeopleReallyType() = all(
        Case("birth date of host", "14 March 1998", null, "Guest: Host's birthday is 14 March, we need a present", "Host: By the way, my birthday is on 14 March 1998"),
        Case("whens hosts bday", "14 mar", null, "Host: my bday is 14 mar :)"),
        Case("Do you know when Host was born?", "14 March 1998", null, "Host: born 14 March 1998, still young"),
        Case("Can you tell me the birthday of my friend Host please", "14 March", null, "Host: Mine? My birthday is 14 March"),
        Case("I discussed something about insurance with Host, what was it", "The insurance runs out in May, we should renew it", null, "Host: The insurance runs out in May, we should renew it", "Guest: Good night"),
        Case("find what Guest said about the loan", "The bank said no to the loan", null, "Guest: Bad news. The bank said no to the loan", "Host: Loan is ok for me"),
        Case("when does the match start", "8.30", null, "Host: Match starts at 8.30, come early"),
        Case("when is our train to Chennai", "6 Jan at 21:15", null, "Host: Booked! Train to Chennai on 6 Jan at 21:15"),
        Case("what time should i pick up the kids", "4", null, "Guest: Please pick up the kids at 4, not later"),
        Case("where did I park the car", "In level 3 near the lift", null, "Me>Guest: Car is parked in level 3 near the lift"),
        Case("where is the meeting", "In room 204", null, "Host: meeting in room 204 at 11"),
        Case("where does Guest live", "In Green Town", null, "Guest: I live in Green Town now, moved last year"),
        Case("which hotel are we staying at", "Lakeview, booked for 3 nights", null, "Host: Hotel is Lakeview, booked for 3 nights"),
        Case("how much do I owe Host", "₹450", null, "Host: You owe me ₹450 for the lunch"),
        Case("how much was the taxi", "Rs. 320", null, "Guest: Taxi was Rs. 320"),
        Case("what was the total price of the sofa", "₹18,500", null, "Guest: Sofa price ₹18,500 with delivery, total"),
        Case("electrician contact number", "07700900234", null, "Host: Electrician: 07700900234", "Host: Plumber: 07700900999"),
        Case("amma birthday eppo", "June 21", null, "Me>Guest: Amma birthday June 21, book the cake"),
        Case("Host veedu enga iruku", "Adyar la", null, "Host: en veedu Adyar la iruku"),
        Case("exam eppo start aagum", "15th", null, "Guest: Exam 15th start aagum"),
        Case("doctor appointment time enna", "5.30 mani ku", null, "Host: doctor appointment 5.30 mani ku"),
        Case("பரீட்சை எப்போ?", "திங்கட்கிழமை", null, "Guest: பரீட்சை திங்கட்கிழமை ஆரம்பம்"),
        Case("சாவி எங்க இருக்கு", "ஃப்ரிட்ஜ் மேல", null, "Host: சாவி ஃப்ரிட்ஜ் மேல வெச்சிருக்கேன்"),
        Case("gate code", "4471#", null, "Host: The gate code is 4471#"),
        Case("What's Host's blood group?", "O positive", null, "Host: My blood group is O positive"),
        Case("what is the name of the doctor", "Dr. Green", null, "Guest: The name of the doctor is Dr. Green"),
        Case("who is coming to the party", "Guest", null, "Guest: I'm coming to the party!", "Host: Sorry, no time"),
        Case("Who told me about the new bakery?", "Host", null, "Host: There is a new bakery at the corner"),
        Case("when did Guest go to Goa", "yesterday", "Wednesday, 2 December 2026", "Guest: We went to Goa yesterday"),
        Case("email id of guest", "guest.one@example.org", null, "Guest: You can write to guest.one@example.org"),
        Case("when is the next holiday", "25 December", null, "Host: Next holiday is 25 December"),
        Case("How old is Host's daughter?", "My daughter is 7 years old", null, "Host: My daughter is 7 years old"),
        Case("Is Guest allergic to nuts?", "I am allergic to nuts, please be careful", null, "Guest: I am allergic to nuts, please be careful"),
        Case("what's the wifi", "Green_5G", null, "Host: The wifi is Green_5G and the password is leaf-88"),
        Case("wifi password?", "leaf-88", null, "Host: The wifi is Green_5G and the password is leaf-88"),
        Case("when is rent due", "5th of every month", null, "Host: Rent is due on the 5th of every month"),
        Case("Host's flight number", "6E 2134", null, "Host: My flight number is 6E 2134"),
        Case("account number of host", "001234567890", null, "Host: Account number 001234567890, name Host"),
        Case("When is the picnic?", "Sunday", "Sunday, 6 December 2026", "Host: Shall we do the picnic on Saturday?", "Host: Ok then the picnic is on Sunday"),
        Case("what did we decide about the curtains", "We take the blue curtains", null, "Host: Which curtains do you like?", "Me>Host: We take the blue curtains"),
    )

    /** A third list, written when the first two were answered. */
    @Test fun asPeopleReallyTypeAgain() = all(
        Case("I forgot Guest's birthday", "2nd of May", null, "Guest: You forgot? It is my birthday on the 2nd of May!"),
        Case("Contact dob", "11.02.1995", "11 February 1995", "Contact: Name: Contact, DOB: 11.02.1995, Green Town"),
        Case("which day is Contact's birthday", "Feb 11", null, "Me>Contact: Is your birthday Feb 11?", "Contact: Yes :)"),
        Case("Host's anniversary", "Our anniversary is on 8 July", null, "Host: Our anniversary is on 8 July"),
        Case("when is Host's wedding anniversary", "8 July", null, "Host: Our wedding anniversary is on 8 July"),
        Case("Hey, when are we leaving for Goa?", "Friday night", "Friday, 4 December 2026", "Guest: We are leaving for Goa on Friday night"),
        Case("when is the parent teacher meeting", "10th December, 11 am", null, "Host: Parent teacher meeting: 10th December, 11 am"),
        Case("what time does the shop close", "9 pm", null, "Host: the shop closes at 9 pm on weekdays"),
        Case("where are you keeping the passport", "In the top drawer", null, "Host: Passport is in the top drawer, I am keeping it there"),
        Case("where should I send the parcel", "Send the parcel to 14, Hill Street, Green Town", null, "Guest: Send the parcel to 14, Hill Street, Green Town"),
        Case("where's the restaurant?", "Next to the cinema", null, "Guest: the restaurant is next to the cinema"),
        Case("what is Guest's new number", "07700 900345", null, "Guest: Hi, this is Guest. My new number is 07700 900345"),
        Case("share the carpenter number", "07700 900543", null, "Me>Host: Can you share the carpenter's number?", "Host: Sure", "Host: 07700 900543"),
        Case("how much money did I give Guest", "5000 rupees", null, "Me>Guest: I gave you 5000 rupees last month"),
        Case("how much is the school fee", "Rs 25,000", null, "Host: School fee is Rs 25,000 for this term"),
        Case("fridge price?", "₹32,990", null, "Host: The fridge costs ₹32,990 online"),
        Case("how many eggs", "two dozen", null, "Me>Host: How many eggs shall I bring?", "Host: two dozen"),
        Case("what medicine does amma take", "Amma takes the blue tablet after dinner", null, "Host: Amma takes the blue tablet after dinner"),
        Case("cinema password", "tulip#19", null, "Guest: cinema password is tulip#19 dont share"),
        Case("What was the name of that book?", "The Quiet Lake", null, "Guest: The name of the book is The Quiet Lake"),
        Case("Who has my charger?", "Guest", null, "Guest: I have your charger, will bring it"),
        Case("who gave the donation", "Host", null, "Host: I gave the donation yesterday"),
        Case("Host enna sonna loan pathi", "loan approve aayiduchu", null, "Host: loan approve aayiduchu", "Guest: loan venam"),
        Case("function enga nadakkuthu", "Lakshmi mahal la", null, "Guest: function Lakshmi mahal la nadakkuthu"),
        Case("Guest birthday epo da", "may 2", null, "Guest: en bday may 2 da"),
        Case("அம்மா பிறந்தநாள் எப்ப", "ஜூன் 21", null, "Me>Guest: அம்மா பிறந்தநாள் ஜூன் 21"),
        Case("மீட்டிங் எத்தனை மணிக்கு", "மாலை 4 மணிக்கு", null, "Host: மீட்டிங் மாலை 4 மணிக்கு"),
        Case("did anyone mention the leak in the bathroom", "The bathroom has a leak again", null, "Host: The bathroom has a leak again"),
        Case("anything about the visa?", "Visa came through!", null, "Guest: Visa came through!"),
        Case("What colour is the new car?", "red", null, "Host: The new car is red"),
    )

    /** What is not there is not answered with something that only looks like it. */
    @Test fun trapsAreNotSteppedInto() = all(
        Case("When is Host's birthday?", null, null, "Host: It's my sister's birthday on 3 May"),
        Case("When is Host's birthday?", null, null, "Host: My birthday party is on Saturday"),
        Case("When is Host's birthday?", null, null, "Me>Host: When is Guest's birthday?", "Host: 2 May"),
        Case("When is Guest's birthday?", "2 May", null, "Me>Host: When is Guest's birthday?", "Host: 2 May"),
        Case("When is Host's birthday?", null, null, "Me>Host: My birthday is on 7 June", "Me>Host: See you on 5 March"),
        Case("When is Host's birthday?", null, null, "Host: When is your birthday?", "Me>Host: 7 June"),
        Case("When is my birthday?", "7 June", null, "Host: When is your birthday?", "Me>Host: 7 June"),
        Case("When is Host's birthday?", null, null, "Me>Host: When is your birthday?", "Me>Host: Mine is on 7 June", "Host: Guess!"),
        Case("What is Guest's address?", null, null, "Guest: What is your address?", "Me>Guest: 5, Lake Road, Green Town"),
        Case("What is my address?", "5, Lake Road, Green Town", null, "Guest: What is your address?", "Me>Guest: 5, Lake Road, Green Town"),
        Case("What is Host's phone number?", null, null, "Host: My new house number is 12", "Guest: My number is 07700 900123"),
        Case("What is Host's phone number?", null, null, "Host: Your order 4512345678 has come"),
        Case("What is the wifi password?", "I forgot the wifi password", null, "Host: I forgot the wifi password"),
        Case("Where is the umbrella?", "I lost my umbrella", null, "Host: I lost my umbrella"),
        Case("How much is the rent?", "The rent goes up", null, "Host: The rent goes up"),
        Case("Who has the key?", "The key fits", null, "Host: The key fits"),
        Case("When is the picnic?", "The picnic was lovely", null, "Host: The picnic was lovely", "Host: Dentist on Monday"),
        Case("What time is the train?", "The train is late", null, "Host: The train is late", "Host: Dinner at 7 pm"),
        Case("What is Host's email?", null, null, "Host: Write to shop@example.com for the refund"),
        Case("When is Player Two's birthday?", null, null, "Host: Player One's birthday is on 1 May"),
    )

    @Test fun whatIsAskedIsUnderstood() {
        fun want(q: String) = Recall.ask(q, people, LocalDate.of(2026, 12, 3)).want
        for ((q, w) in listOf("What gift shall we buy for Host's birthday?" to Want.THING, "When is Host's birthday party?" to Want.WHEN, "Where was Host born?" to Want.WHERE, "At what time do we meet?" to Want.TIME, "ethana mani ku train?" to Want.TIME,
            "What did Host say yesterday?" to Want.SAID, "Who has the key?" to Want.WHO, "Host number" to Want.PHONE, "Host's contact number" to Want.PHONE, "What is Contact's phone number?" to Want.PHONE, "hotel address" to Want.WHERE, "Did we talk about money?" to Want.SAID)) assertEquals(q, w, want(q))
        assertEquals("contact", Recall.ask("What is Contact's phone number?", people).persons.single().word)
        assertTrue(Recall.ask("What is Host's contact number?", people).persons.single().word == "host")
        val y = Recall.ask("What did Host say yesterday?", people, LocalDate.of(2026, 12, 3))
        assertEquals(LocalDate.of(2026, 12, 2), y.since!!.start); assertTrue(y.onlyPersons)
        assertTrue(Recall.ask("🙂 ?!", people).empty); assertTrue(Recall.ask("What is this?", people).empty); assertTrue(Recall.ask("", people).empty)
    }

    @Test fun endingsAreTakenOff() {
        assertEquals("key", Recall.stem("keys", false)); assertEquals("meet", Recall.stem("meeting", false)); assertEquals("bus", Recall.stem("bus", false)); assertEquals("glass", Recall.stem("glass", false))
        assertEquals("kalyan", Recall.stem("kalyanathuku", true)); assertEquals("கல்யாண", Recall.stem("கல்யாணத்துக்கு", false)); assertEquals("கல்யாண", Recall.stem("கல்யாணம்", false))
        assertEquals(listOf("Call Dr. Host at 5.30 pm.", "Pay Rs. 500!", "Good"), Recall.parts("Call Dr. Host at 5.30 pm. Pay Rs. 500! Good"))
    }

    /** Thousands of messages, and strange ones, are gone through without a stumble and without a wait. */
    @Test fun longAndStrangeTexts() {
        val asked = listOf("When is Host's birthday?", "Where is the key?", "What is the wifi password?", "How much is the rent?", "What did we say about the plumber?", "Host's phone number").map { Recall.ask(it, people) }
        val texts = listOf("", " ", "?", "...", "😀😀😀", "key ".repeat(900), "a".repeat(4_000), "99/99/9999 birthday", "31/2/2026 birthday", "birthday 30 February", "my birthday is", "password is", "password:", "is the password", "at at at at key at", "₹", "+", "(((((((((((((((((((( 1", "key at", "key in the", "\u0BCD\u0BCD birthday", "\uD83D birthday 1 May", "1 2 3 4 5 6 7 8 9 0 1 2 3 4 5 6 7 8 9 0 phone",
            "http://", "www.", "@", "@@@ mail", "birthday " + "1/1/1 ".repeat(300), "key " + "in the big ".repeat(300))
        asked.forEach { q -> texts.forEach { t -> n = 0; val l = line("Host: x").let { Line(1, t, "Host", "Host", false, it.at) }; Recall.weigh(q, l, zone); Recall.reply(q, l, listOf(l, Line(2, t, "", "Host", true, l.at)), zone) } }
        val many = List(3_000) { line("Host: Good morning number $it, the key is under the pot and my birthday is on ${it % 28 + 1} March, see you at ten near the old bridge") }
        val from = System.nanoTime(); many.forEach { Recall.weigh(asked[0], it, zone) }; val ms = (System.nanoTime() - from) / 1_000_000
        println("RECALL 3000 messages in $ms ms"); assertTrue("$ms ms", ms < 6_000)
    }
}
