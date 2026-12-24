import Foundation

/// The glyph of a sport, by its catalogue name first and then by what a free-typed label contains.
/// Twin of `sportIcon` in the Android WorkoutsScreen.kt.
func tupSportIcon(_ sport: String) -> String {
    let s = sport.lowercased().trimmingCharacters(in: .whitespaces)
    switch s {
    case "running", "treadmill run": return "DirectionsRun"
    case "walking", "treadmill walk": return "DirectionsWalk"
    case "hiking", "rucking": return "Hiking"
    case "cycling", "indoor cycle", "spinning", "mountain biking": return "DirectionsBike"
    case "open-water swim", "pool swim", "water polo": return "Pool"
    case "rowing", "row machine": return "Rowing"
    case "kayaking", "stand-up paddleboard": return "Kayaking"
    case "surfing": return "Surfing"
    case "sailing": return "Sailing"
    case "scuba diving": return "ScubaDiving"
    case "skiing": return "DownhillSkiing"
    case "snowboarding": return "Snowboarding"
    case "snowshoeing": return "Snowshoeing"
    case "ice skating": return "IceSkating"
    case "inline skating", "skateboarding": return "Skateboarding"
    case "hiit", "gymnastics": return "SportsGymnastics"
    case "yoga", "pilates", "stretching", "meditation": return "SelfImprovement"
    case "boxing", "martial arts", "kickboxing", "fencing": return "SportsMartialArts"
    case "basketball", "netball": return "SportsBasketball"
    case "soccer", "gaelic football": return "SportsSoccer"
    case "american football", "australian football": return "SportsFootball"
    case "rugby": return "SportsRugby"
    case "cricket": return "SportsCricket"
    case "baseball", "softball", "bowling": return "SportsBaseball"
    case "handball": return "SportsHandball"
    case "ice hockey", "field hockey", "lacrosse": return "SportsHockey"
    case "tennis", "badminton", "squash", "racquetball", "table tennis", "padel", "pickleball": return "SportsTennis"
    case "volleyball", "sand volleyball", "spikeball": return "SportsVolleyball"
    case "golf": return "SportsGolf"
    case "climbing": return "Terrain"
    case "wheelchair": return "Accessible"
    case "gaming": return "SportsEsports"
    case "motor racing": return "SportsMotorsports"
    default: break
    }
    func has(_ words: String...) -> Bool { words.contains { s.contains($0) } }
    if has("run") { return "DirectionsRun" }
    if has("walk", "hike") { return "DirectionsWalk" }
    if has("cycl", "bike", "ride", "spin") { return "DirectionsBike" }
    if has("swim", "water polo", "waterpolo") { return "Pool" }
    if has("row") { return "Rowing" }
    if has("kayak", "paddle") { return "Kayaking" }
    if has("surf") { return "Surfing" }
    if has("sail") { return "Sailing" }
    if has("scuba", "dive") { return "ScubaDiving" }
    if has("snowboard") { return "Snowboarding" }
    if has("ski") { return "DownhillSkiing" }
    if has("skat", "board") { return "Skateboarding" }
    if has("cricket") { return "SportsCricket" }
    if has("rugby") { return "SportsRugby" }
    if has("hockey") { return "SportsHockey" }
    if has("handball") { return "SportsHandball" }
    if has("softball", "baseball", "bowl") { return "SportsBaseball" }
    if has("yoga", "pilates", "meditat", "stretch") { return "SelfImprovement" }
    if has("strength", "weight", "lift") { return "FitnessCenter" }
    if has("box", "martial", "jiu", "judo", "karate", "muay", "wrestl", "fenc") { return "SportsMartialArts" }
    if has("hiit", "functional", "gymnast") { return "SportsGymnastics" }
    if has("tennis", "padel", "pickle", "squash", "racquet", "badminton") { return "SportsTennis" }
    if has("volleyball") { return "SportsVolleyball" }
    if has("golf") { return "SportsGolf" }
    if has("climb") { return "Terrain" }
    if has("soccer", "football") { return "SportsSoccer" }
    if has("basketball", "netball") { return "SportsBasketball" }
    if has("gaming", "esport") { return "SportsEsports" }
    if has("motor", "racing") { return "SportsMotorsports" }
    if has("wheelchair") { return "Accessible" }
    return "FitnessCenter"
}
