package games

import "encoding/json"

// Static data of Santhai: the 36-square board and the 16 News cards.
// It never changes during a match; clients bundle docs/santhai-board.json.

const (
	sSquares   = 36
	sStartCash = 1500
	sPassStart = 200
	sHoldFee   = 50
	sMaxRounds = 25
	sCustoms   = 9
)

type sSquare struct {
	Index     int    `json:"index"`
	Type      string `json:"type"` // start town ferry workshop news toll customs rest goCustoms
	Name      string `json:"name"`
	Good      string `json:"good,omitempty"`
	Group     int    `json:"group"` // 0..7 for towns, -1 otherwise
	Colour    string `json:"colour,omitempty"`
	Price     int    `json:"price,omitempty"`
	Rents     []int  `json:"rents,omitempty"` // town: base,1..4 stalls,warehouse; ferry: by number owned; workshop: dice multipliers (one, both)
	BuildCost int    `json:"buildCost,omitempty"`
	Mortgage  int    `json:"mortgage,omitempty"`
	Amount    int    `json:"amount,omitempty"` // toll
}

type sNewsCard struct {
	ID   int    `json:"id"`
	Key  string `json:"key"`
	Kind string `json:"kind"` // collect pay perBuilding moveTo back nearestFerry nearestWorkshop holdPass customs
	Arg  int    `json:"arg,omitempty"`
	Arg2 int    `json:"arg2,omitempty"`
	Text string `json:"text"`
}

var sColours = [8]string{"clay", "lagoon", "orchid", "ochre", "vermilion", "lemon", "palm", "midnight"}
var sGroupBuild = [8]int{50, 50, 100, 100, 150, 150, 200, 200}
var sRentMult = [6]int{1, 4, 10, 25, 40, 60}

var sNews = []sNewsCard{
	{0, "fair-day", "collect", 120, 0, "A festival crowd buys out your stall. Collect 120."},
	{1, "grain-levy", "pay", 80, 0, "The guild levies your grain store. Pay 80."},
	{2, "harbour-run", "moveTo", 0, 0, "A fast boat takes you back to Threshold. Advance there and collect the passing bonus."},
	{3, "trade-winds", "nearestFerry", 0, 0, "The winds are fair. Advance to the nearest ferry."},
	{4, "river-flood", "perBuilding", 40, 115, "The river floods. Pay 40 per stall and 115 per warehouse."},
	{5, "guild-bonus", "collect", 50, 0, "The merchants' guild pays a bonus. Collect 50."},
	{6, "lost-cart", "back", 3, 0, "A cart goes astray. Go back 3 squares."},
	{7, "customs-pardon-a", "holdPass", 0, 0, "A clerk owes you a favour. Keep this card to leave Customs for free."},
	{8, "customs-raid", "customs", 0, 0, "Inspectors find an unsealed crate. Go to Customs."},
	{9, "debt-repaid", "collect", 200, 0, "An old debt is repaid. Collect 200."},
	{10, "road-repairs", "perBuilding", 25, 100, "The road needs mending. Pay 25 per stall and 100 per warehouse."},
	{11, "pearl-find", "moveTo", 24, 0, "A diver's tip leads you to Muthu Thurai. Advance there; collect the passing bonus if you pass Threshold."},
	{12, "well-digging", "pay", 100, 0, "You fund a new well. Pay 100."},
	{13, "customs-pardon-b", "holdPass", 0, 0, "A second pardon. Keep this card to leave Customs for free."},
	{14, "pilgrim-tip", "collect", 30, 0, "Pilgrims leave a tip. Collect 30."},
	{15, "caravan-guide", "nearestWorkshop", 0, 0, "A caravan guide leads you on. Advance to the nearest workshop."},
}

var sBoard []sSquare
var sGroups [8][]int

func init() {
	sBoard = make([]sSquare, sSquares)
	for i := range sBoard {
		sBoard[i] = sSquare{Index: i, Group: -1}
	}
	special := func(i int, typ, name string) { sBoard[i].Type, sBoard[i].Name = typ, name }
	special(0, "start", "Threshold")
	special(9, "customs", "Customs House")
	special(18, "rest", "Rest Garden")
	special(27, "goCustoms", "Customs Gate")
	for _, i := range []int{3, 20, 34} {
		special(i, "news", "News")
	}
	for i, n := range map[int]string{5: "Neerkal Ferry", 14: "Padagu Ferry", 23: "Alai Ferry"} {
		special(i, "ferry", n)
		sBoard[i].Price, sBoard[i].Mortgage, sBoard[i].Rents = 200, 100, []int{25, 50, 100}
	}
	for i, n := range map[int]string{11: "Oil Press", 32: "Foundry"} {
		special(i, "workshop", n)
		sBoard[i].Price, sBoard[i].Mortgage, sBoard[i].Rents = 150, 75, []int{4, 10}
	}
	special(4, "toll", "Harbour Toll")
	sBoard[4].Amount = 150
	special(30, "toll", "Road Toll")
	sBoard[30].Amount = 100
	towns := []struct {
		idx         int
		name, good  string
		group, p, b int
	}{
		{1, "Uppuvadi", "salt", 0, 55, 2}, {2, "Karuvel Gate", "palm sugar", 0, 65, 3},
		{6, "Thenmalai", "honey", 1, 100, 5}, {7, "Veppur", "neem oil", 1, 105, 5}, {8, "Ilanji Pettai", "turmeric", 1, 120, 6},
		{10, "Koorai Thurai", "coir rope", 2, 140, 7}, {12, "Mannar Kuppam", "clay toys", 2, 150, 8}, {13, "Sarugu Odai", "leaf plates", 2, 165, 9},
		{15, "Nellikkara", "gooseberry pickle", 3, 180, 10}, {16, "Pavala Nagar", "coral beads", 3, 185, 11}, {17, "Vetiver Paadi", "vetiver", 3, 200, 12},
		{19, "Thoppur", "tamarind", 4, 220, 13}, {21, "Perun Ur", "brass", 4, 230, 14}, {22, "Alagu Kottai", "handloom", 4, 245, 15},
		{24, "Muthu Thurai", "pearls", 5, 260, 16}, {25, "Milagu Kottai", "pepper", 5, 270, 17}, {26, "Vellai Kudil", "cotton", 5, 285, 18},
		{28, "Pattu Nagar", "silk", 6, 300, 19}, {29, "Chandana Vanam", "sandalwood", 6, 310, 20}, {31, "Ponni Pettai", "rice", 6, 330, 22},
		{33, "Kadal Mugam", "cardamom", 7, 360, 25}, {35, "Aranmanai Pettai", "zari thread", 7, 400, 30},
	}
	for _, t := range towns {
		q := &sBoard[t.idx]
		q.Type, q.Name, q.Good, q.Group, q.Colour = "town", t.name, t.good, t.group, sColours[t.group]
		q.Price, q.Mortgage, q.BuildCost = t.p, t.p/2, sGroupBuild[t.group]
		for _, m := range sRentMult {
			q.Rents = append(q.Rents, t.b*m)
		}
		sGroups[t.group] = append(sGroups[t.group], t.idx)
	}
}

func sOwnable(i int) bool {
	if i < 0 || i >= sSquares {
		return false
	}
	t := sBoard[i].Type
	return t == "town" || t == "ferry" || t == "workshop"
}

// SanthaiBoardJSON returns the static board and news deck as the client bundles it.
func SanthaiBoardJSON() []byte {
	b, _ := json.MarshalIndent(map[string]any{
		"version": 1, "squares": sBoard, "news": sNews,
		"rules": map[string]any{"startCash": sStartCash, "passStart": sPassStart, "holdFee": sHoldFee,
			"maxRounds": sMaxRounds, "customsSquare": sCustoms, "maxBuild": 5, "auctionStep": 10},
	}, "", "  ")
	return b
}
