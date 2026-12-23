// Static data of Santhai: the 36-square board and the 16 News cards.
// It never changes during a match; clients bundle docs/santhai-board.json.

export const sSquares = 36;
export const sStartCash = 1500;
export const sPassStart = 200;
export const sHoldFee = 50;
export const sMaxRounds = 25;
export const sCustoms = 9;

export interface SSquare {
  index: number;
  type: string; // start town ferry workshop news toll customs rest goCustoms
  name: string;
  good: string;
  group: number; // 0..7 for towns, -1 otherwise
  colour: string;
  price: number;
  rents: number[]; // town: base,1..4 stalls,warehouse; ferry: by number owned; workshop: dice multipliers (one, both)
  buildCost: number;
  mortgage: number;
  amount: number; // toll
}

export interface SNewsCard {
  id: number;
  key: string;
  kind: string; // collect pay perBuilding moveTo back nearestFerry nearestWorkshop holdPass customs
  arg: number;
  arg2: number;
  text: string;
}

const sColours = ["clay", "lagoon", "orchid", "ochre", "vermilion", "lemon", "palm", "midnight"];
const sGroupBuild = [50, 50, 100, 100, 150, 150, 200, 200];
const sRentMult = [1, 4, 10, 25, 40, 60];

function card(id: number, key: string, kind: string, arg: number, arg2: number, text: string): SNewsCard {
  return { id, key, kind, arg, arg2, text };
}

export const sNews: SNewsCard[] = [
  card(0, "fair-day", "collect", 120, 0, "A festival crowd buys out your stall. Collect 120."),
  card(1, "grain-levy", "pay", 80, 0, "The guild levies your grain store. Pay 80."),
  card(2, "harbour-run", "moveTo", 0, 0, "A fast boat takes you back to Threshold. Advance there and collect the passing bonus."),
  card(3, "trade-winds", "nearestFerry", 0, 0, "The winds are fair. Advance to the nearest ferry."),
  card(4, "river-flood", "perBuilding", 40, 115, "The river floods. Pay 40 per stall and 115 per warehouse."),
  card(5, "guild-bonus", "collect", 50, 0, "The merchants' guild pays a bonus. Collect 50."),
  card(6, "lost-cart", "back", 3, 0, "A cart goes astray. Go back 3 squares."),
  card(7, "customs-pardon-a", "holdPass", 0, 0, "A clerk owes you a favour. Keep this card to leave Customs for free."),
  card(8, "customs-raid", "customs", 0, 0, "Inspectors find an unsealed crate. Go to Customs."),
  card(9, "debt-repaid", "collect", 200, 0, "An old debt is repaid. Collect 200."),
  card(10, "road-repairs", "perBuilding", 25, 100, "The road needs mending. Pay 25 per stall and 100 per warehouse."),
  card(11, "pearl-find", "moveTo", 24, 0, "A diver's tip leads you to Muthu Thurai. Advance there; collect the passing bonus if you pass Threshold."),
  card(12, "well-digging", "pay", 100, 0, "You fund a new well. Pay 100."),
  card(13, "customs-pardon-b", "holdPass", 0, 0, "A second pardon. Keep this card to leave Customs for free."),
  card(14, "pilgrim-tip", "collect", 30, 0, "Pilgrims leave a tip. Collect 30."),
  card(15, "caravan-guide", "nearestWorkshop", 0, 0, "A caravan guide leads you on. Advance to the nearest workshop."),
];

export const sBoard: SSquare[] = [];
export const sGroups: number[][] = [[], [], [], [], [], [], [], []];

function buildBoard(): void {
  for (let i = 0; i < sSquares; i++) {
    sBoard.push({
      index: i, type: "", name: "", good: "", group: -1, colour: "",
      price: 0, rents: [], buildCost: 0, mortgage: 0, amount: 0,
    });
  }
  const special = (i: number, typ: string, name: string): SSquare => {
    const q = sBoard[i]!;
    q.type = typ;
    q.name = name;
    return q;
  };
  special(0, "start", "Threshold");
  special(9, "customs", "Customs House");
  special(18, "rest", "Rest Garden");
  special(27, "goCustoms", "Customs Gate");
  for (const i of [3, 20, 34]) special(i, "news", "News");
  const ferries: [number, string][] = [[5, "Neerkal Ferry"], [14, "Padagu Ferry"], [23, "Alai Ferry"]];
  for (const [i, n] of ferries) {
    const q = special(i, "ferry", n);
    q.price = 200;
    q.mortgage = 100;
    q.rents = [25, 50, 100];
  }
  const shops: [number, string][] = [[11, "Oil Press"], [32, "Foundry"]];
  for (const [i, n] of shops) {
    const q = special(i, "workshop", n);
    q.price = 150;
    q.mortgage = 75;
    q.rents = [4, 10];
  }
  special(4, "toll", "Harbour Toll").amount = 150;
  special(30, "toll", "Road Toll").amount = 100;
  // idx, name, good, group, price, base rent
  const towns: [number, string, string, number, number, number][] = [
    [1, "Uppuvadi", "salt", 0, 55, 2], [2, "Karuvel Gate", "palm sugar", 0, 65, 3],
    [6, "Thenmalai", "honey", 1, 100, 5], [7, "Veppur", "neem oil", 1, 105, 5], [8, "Ilanji Pettai", "turmeric", 1, 120, 6],
    [10, "Koorai Thurai", "coir rope", 2, 140, 7], [12, "Mannar Kuppam", "clay toys", 2, 150, 8], [13, "Sarugu Odai", "leaf plates", 2, 165, 9],
    [15, "Nellikkara", "gooseberry pickle", 3, 180, 10], [16, "Pavala Nagar", "coral beads", 3, 185, 11], [17, "Vetiver Paadi", "vetiver", 3, 200, 12],
    [19, "Thoppur", "tamarind", 4, 220, 13], [21, "Perun Ur", "brass", 4, 230, 14], [22, "Alagu Kottai", "handloom", 4, 245, 15],
    [24, "Muthu Thurai", "pearls", 5, 260, 16], [25, "Milagu Kottai", "pepper", 5, 270, 17], [26, "Vellai Kudil", "cotton", 5, 285, 18],
    [28, "Pattu Nagar", "silk", 6, 300, 19], [29, "Chandana Vanam", "sandalwood", 6, 310, 20], [31, "Ponni Pettai", "rice", 6, 330, 22],
    [33, "Kadal Mugam", "cardamom", 7, 360, 25], [35, "Aranmanai Pettai", "zari thread", 7, 400, 30],
  ];
  for (const [idx, name, good, group, p, b] of towns) {
    const q = sBoard[idx]!;
    q.type = "town";
    q.name = name;
    q.good = good;
    q.group = group;
    q.colour = sColours[group]!;
    q.price = p;
    q.mortgage = Math.trunc(p / 2);
    q.buildCost = sGroupBuild[group]!;
    for (const m of sRentMult) q.rents.push(b * m);
    sGroups[group]!.push(idx);
  }
}
buildBoard();

export function sOwnable(i: number): boolean {
  if (!Number.isInteger(i) || i < 0 || i >= sSquares) return false;
  const t = sBoard[i]!.type;
  return t === "town" || t === "ferry" || t === "workshop";
}

/** The static board and news deck as the client bundles it (indented JSON text). */
export function santhaiBoardJSON(): string {
  // Same omission rule as Go's omitempty: zero numbers, empty strings and empty lists are left out.
  const squares = sBoard.map((q) => {
    const o: Record<string, unknown> = { index: q.index, type: q.type, name: q.name };
    if (q.good !== "") o["good"] = q.good;
    o["group"] = q.group;
    if (q.colour !== "") o["colour"] = q.colour;
    if (q.price !== 0) o["price"] = q.price;
    if (q.rents.length > 0) o["rents"] = q.rents.slice();
    if (q.buildCost !== 0) o["buildCost"] = q.buildCost;
    if (q.mortgage !== 0) o["mortgage"] = q.mortgage;
    if (q.amount !== 0) o["amount"] = q.amount;
    return o;
  });
  const news = sNews.map((c) => {
    const o: Record<string, unknown> = { id: c.id, key: c.key, kind: c.kind };
    if (c.arg !== 0) o["arg"] = c.arg;
    if (c.arg2 !== 0) o["arg2"] = c.arg2;
    o["text"] = c.text;
    return o;
  });
  return JSON.stringify(
    {
      version: 1,
      squares,
      news,
      rules: {
        startCash: sStartCash, passStart: sPassStart, holdFee: sHoldFee,
        maxRounds: sMaxRounds, customsSquare: sCustoms, maxBuild: 5, auctionStep: 10,
      },
    },
    null,
    2,
  );
}
