package app.relay.core

/** A city for whoever does not let the app know where the phone is. The places are public facts, to a tenth of a degree. [zone]: its clock. */
class City(val name: String, val land: String, val lat: Double, val lon: Double, val zone: String)

object Cities {
    val all: List<City> by lazy { LIST.lines().map { it.split('|') }.map { (n, l, a, o, z) -> City(n, l, a.toDouble(), o.toDouble(), z) } }

    /** What fits [text], by city or country; without a text those on the clock [zone] come first, as the list has them, then the others by name. */
    fun find(text: String, zone: String): List<City> {
        val t = text.trim(); if (t.isEmpty()) return all.partition { it.zone == zone || zone == "Asia/Calcutta" && it.zone == "Asia/Kolkata" }.let { (near, far) -> near + far.sortedBy { it.name } }
        return all.filter { it.name.contains(t, true) || it.land.startsWith(t, true) }.sortedBy { !it.name.startsWith(t, true) }
    }

    private const val LIST = """Chennai|India|13.1|80.3|Asia/Kolkata
Coimbatore|India|11.0|77.0|Asia/Kolkata
Madurai|India|9.9|78.1|Asia/Kolkata
Tiruchirappalli|India|10.8|78.7|Asia/Kolkata
Salem|India|11.7|78.1|Asia/Kolkata
Tirunelveli|India|8.7|77.7|Asia/Kolkata
Puducherry|India|11.9|79.8|Asia/Kolkata
Bengaluru|India|13.0|77.6|Asia/Kolkata
Mysuru|India|12.3|76.6|Asia/Kolkata
Hyderabad|India|17.4|78.5|Asia/Kolkata
Vijayawada|India|16.5|80.6|Asia/Kolkata
Visakhapatnam|India|17.7|83.2|Asia/Kolkata
Kochi|India|9.9|76.3|Asia/Kolkata
Thiruvananthapuram|India|8.5|77.0|Asia/Kolkata
Kozhikode|India|11.3|75.8|Asia/Kolkata
Mumbai|India|19.1|72.9|Asia/Kolkata
Pune|India|18.5|73.9|Asia/Kolkata
Nagpur|India|21.1|79.1|Asia/Kolkata
Goa (Panaji)|India|15.5|73.8|Asia/Kolkata
Ahmedabad|India|23.0|72.6|Asia/Kolkata
Surat|India|21.2|72.8|Asia/Kolkata
Jaipur|India|26.9|75.8|Asia/Kolkata
Delhi|India|28.6|77.2|Asia/Kolkata
Chandigarh|India|30.7|76.8|Asia/Kolkata
Srinagar|India|34.1|74.8|Asia/Kolkata
Lucknow|India|26.8|80.9|Asia/Kolkata
Varanasi|India|25.3|83.0|Asia/Kolkata
Bhopal|India|23.3|77.4|Asia/Kolkata
Indore|India|22.7|75.9|Asia/Kolkata
Raipur|India|21.3|81.6|Asia/Kolkata
Patna|India|25.6|85.1|Asia/Kolkata
Ranchi|India|23.3|85.3|Asia/Kolkata
Bhubaneswar|India|20.3|85.8|Asia/Kolkata
Kolkata|India|22.6|88.4|Asia/Kolkata
Guwahati|India|26.1|91.7|Asia/Kolkata
Port Blair|India|11.6|92.7|Asia/Kolkata
Colombo|Sri Lanka|6.9|79.9|Asia/Colombo
Jaffna|Sri Lanka|9.7|80.0|Asia/Colombo
Kathmandu|Nepal|27.7|85.3|Asia/Kathmandu
Dhaka|Bangladesh|23.8|90.4|Asia/Dhaka
Karachi|Pakistan|24.9|67.0|Asia/Karachi
Lahore|Pakistan|31.5|74.3|Asia/Karachi
Male|Maldives|4.2|73.5|Indian/Maldives
Kabul|Afghanistan|34.5|69.2|Asia/Kabul
Tehran|Iran|35.7|51.4|Asia/Tehran
Dubai|United Arab Emirates|25.2|55.3|Asia/Dubai
Muscat|Oman|23.6|58.4|Asia/Muscat
Doha|Qatar|25.3|51.5|Asia/Qatar
Kuwait City|Kuwait|29.4|48.0|Asia/Kuwait
Riyadh|Saudi Arabia|24.7|46.7|Asia/Riyadh
Jeddah|Saudi Arabia|21.5|39.2|Asia/Riyadh
Jerusalem|Israel and Palestine|31.8|35.2|Asia/Jerusalem
Istanbul|Turkey|41.0|29.0|Europe/Istanbul
Tashkent|Uzbekistan|41.3|69.2|Asia/Tashkent
Yangon|Myanmar|16.8|96.2|Asia/Yangon
Bangkok|Thailand|13.8|100.5|Asia/Bangkok
Kuala Lumpur|Malaysia|3.1|101.7|Asia/Kuala_Lumpur
Penang|Malaysia|5.4|100.3|Asia/Kuala_Lumpur
Singapore|Singapore|1.4|103.8|Asia/Singapore
Jakarta|Indonesia|-6.2|106.8|Asia/Jakarta
Hanoi|Vietnam|21.0|105.8|Asia/Ho_Chi_Minh
Ho Chi Minh City|Vietnam|10.8|106.7|Asia/Ho_Chi_Minh
Manila|Philippines|14.6|121.0|Asia/Manila
Hong Kong|China|22.3|114.2|Asia/Hong_Kong
Beijing|China|39.9|116.4|Asia/Shanghai
Shanghai|China|31.2|121.5|Asia/Shanghai
Taipei|Taiwan|25.0|121.6|Asia/Taipei
Seoul|South Korea|37.6|127.0|Asia/Seoul
Tokyo|Japan|35.7|139.7|Asia/Tokyo
Osaka|Japan|34.7|135.5|Asia/Tokyo
Perth|Australia|-31.9|115.9|Australia/Perth
Darwin|Australia|-12.5|130.8|Australia/Darwin
Adelaide|Australia|-34.9|138.6|Australia/Adelaide
Brisbane|Australia|-27.5|153.0|Australia/Brisbane
Sydney|Australia|-33.9|151.2|Australia/Sydney
Melbourne|Australia|-37.8|145.0|Australia/Melbourne
Auckland|New Zealand|-36.8|174.8|Pacific/Auckland
Suva|Fiji|-18.1|178.4|Pacific/Fiji
Honolulu|United States|21.3|-157.9|Pacific/Honolulu
Anchorage|United States|61.2|-149.9|America/Anchorage
Los Angeles|United States|34.1|-118.2|America/Los_Angeles
San Francisco|United States|37.8|-122.4|America/Los_Angeles
Seattle|United States|47.6|-122.3|America/Los_Angeles
Denver|United States|39.7|-105.0|America/Denver
Dallas|United States|32.8|-96.8|America/Chicago
Houston|United States|29.8|-95.4|America/Chicago
Chicago|United States|41.9|-87.6|America/Chicago
Atlanta|United States|33.7|-84.4|America/New_York
Miami|United States|25.8|-80.2|America/New_York
Washington|United States|38.9|-77.0|America/New_York
New York|United States|40.7|-74.0|America/New_York
Boston|United States|42.4|-71.1|America/New_York
Vancouver|Canada|49.3|-123.1|America/Vancouver
Toronto|Canada|43.7|-79.4|America/Toronto
Montreal|Canada|45.5|-73.6|America/Toronto
Mexico City|Mexico|19.4|-99.1|America/Mexico_City
Bogota|Colombia|4.7|-74.1|America/Bogota
Lima|Peru|-12.0|-77.0|America/Lima
Santiago|Chile|-33.4|-70.7|America/Santiago
Buenos Aires|Argentina|-34.6|-58.4|America/Argentina/Buenos_Aires
Sao Paulo|Brazil|-23.6|-46.6|America/Sao_Paulo
Reykjavik|Iceland|64.1|-21.9|Atlantic/Reykjavik
Dublin|Ireland|53.3|-6.3|Europe/Dublin
London|United Kingdom|51.5|-0.1|Europe/London
Edinburgh|United Kingdom|56.0|-3.2|Europe/London
Lisbon|Portugal|38.7|-9.1|Europe/Lisbon
Madrid|Spain|40.4|-3.7|Europe/Madrid
Barcelona|Spain|41.4|2.2|Europe/Madrid
Paris|France|48.9|2.4|Europe/Paris
Brussels|Belgium|50.9|4.4|Europe/Brussels
Amsterdam|Netherlands|52.4|4.9|Europe/Amsterdam
Berlin|Germany|52.5|13.4|Europe/Berlin
Hamburg|Germany|53.6|10.0|Europe/Berlin
Munich|Germany|48.1|11.6|Europe/Berlin
Frankfurt|Germany|50.1|8.7|Europe/Berlin
Zurich|Switzerland|47.4|8.5|Europe/Zurich
Vienna|Austria|48.2|16.4|Europe/Vienna
Rome|Italy|41.9|12.5|Europe/Rome
Milan|Italy|45.5|9.2|Europe/Rome
Copenhagen|Denmark|55.7|12.6|Europe/Copenhagen
Oslo|Norway|59.9|10.8|Europe/Oslo
Tromso|Norway|69.6|19.0|Europe/Oslo
Stockholm|Sweden|59.3|18.1|Europe/Stockholm
Helsinki|Finland|60.2|24.9|Europe/Helsinki
Warsaw|Poland|52.2|21.0|Europe/Warsaw
Prague|Czechia|50.1|14.4|Europe/Prague
Budapest|Hungary|47.5|19.0|Europe/Budapest
Athens|Greece|38.0|23.7|Europe/Athens
Kyiv|Ukraine|50.5|30.5|Europe/Kyiv
Moscow|Russia|55.8|37.6|Europe/Moscow
Cairo|Egypt|30.0|31.2|Africa/Cairo
Casablanca|Morocco|33.6|-7.6|Africa/Casablanca
Lagos|Nigeria|6.5|3.4|Africa/Lagos
Accra|Ghana|5.6|-0.2|Africa/Accra
Addis Ababa|Ethiopia|9.0|38.7|Africa/Addis_Ababa
Nairobi|Kenya|-1.3|36.8|Africa/Nairobi
Dar es Salaam|Tanzania|-6.8|39.3|Africa/Dar_es_Salaam
Port Louis|Mauritius|-20.2|57.5|Indian/Mauritius
Durban|South Africa|-29.9|31.0|Africa/Johannesburg
Johannesburg|South Africa|-26.2|28.0|Africa/Johannesburg
Cape Town|South Africa|-33.9|18.4|Africa/Johannesburg"""
}
