import Foundation

/// The name of a sport on screen. Records, filters and recents keep the English name; only what is read
/// changes with the language.
enum SportWords {
    static func shown(_ name: String) -> String {
        guard AppLanguage.activeLocale.language.languageCode?.identifier == "pt" else { return name }
        return pt[name.lowercased()] ?? name
    }

    /// The names of a sport a search may be typed in.
    static func matches(_ name: String, _ typed: String) -> Bool {
        [name, shown(name)].contains { $0.range(of: typed, options: [.caseInsensitive, .diacriticInsensitive]) != nil }
    }

    /// The English name behind a typed one; `kept` stays when the field still shows it.
    static func stored(_ typed: String, kept: String? = nil) -> String {
        let t = typed.trimmingCharacters(in: .whitespaces)
        if let kept, shown(kept).caseInsensitiveCompare(t) == .orderedSame { return kept }
        return WorkoutCatalog.all.first { shown($0.name).caseInsensitiveCompare(t) == .orderedSame }?.name ?? typed
    }

    private static let pt: [String: String] = [
        "activity": "Atividade", "other": "Outro", "workout": "Treino",
        "running": "Corrida", "run": "Corrida", "treadmill run": "Corrida na esteira", "walking": "Caminhada", "walk": "Caminhada",
        "treadmill walk": "Caminhada na esteira", "nordic walking": "Caminhada nórdica", "hiking": "Trilha", "hike": "Trilha",
        "rucking": "Caminhada com peso", "snowshoeing": "Caminhada na neve",
        "cycling": "Ciclismo", "cycle": "Ciclismo", "indoor cycle": "Bicicleta ergométrica", "spinning": "Spinning", "mountain biking": "Mountain bike",
        "swimming": "Natação", "swim": "Natação", "pool swim": "Natação na piscina", "open-water swim": "Natação em águas abertas", "water polo": "Polo aquático",
        "rowing": "Remo", "row machine": "Remo ergométrico", "kayaking": "Caiaque", "stand-up paddleboard": "Stand-up paddle",
        "surfing": "Surfe", "sailing": "Vela", "scuba diving": "Mergulho", "kiteboarding": "Kitesurf",
        "skiing": "Esqui", "snowboarding": "Snowboard", "ice skating": "Patinação no gelo", "inline skating": "Patins", "skateboarding": "Skate",
        "strength": "Musculação", "strength training": "Musculação", "weightlifting": "Levantamento de peso", "powerlifting": "Powerlifting",
        "bodybuilding": "Fisiculturismo", "calisthenics": "Calistenia", "elliptical": "Elíptico", "stair climber": "Escada", "jump rope": "Pular corda",
        "boot camp": "Treino funcional", "gymnastics": "Ginástica", "yoga": "Ioga", "stretching": "Alongamento", "meditation": "Meditação",
        "boxing": "Boxe", "martial arts": "Artes marciais", "judo": "Judô", "jiu jitsu": "Jiu-jítsu", "fencing": "Esgrima",
        "basketball": "Basquete", "soccer": "Futebol", "american football": "Futebol americano", "australian football": "Futebol australiano",
        "gaelic football": "Futebol gaélico", "rugby": "Rúgbi", "cricket": "Críquete", "baseball": "Beisebol", "softball": "Softbol", "handball": "Handebol",
        "ice hockey": "Hóquei no gelo", "field hockey": "Hóquei na grama", "tennis": "Tênis", "table tennis": "Tênis de mesa",
        "volleyball": "Vôlei", "sand volleyball": "Vôlei de praia", "racquetball": "Raquetebol", "golf": "Golfe", "disc golf": "Golfe de disco",
        "bowling": "Boliche", "billiards": "Sinuca", "darts": "Dardos", "archery": "Arco e flecha", "climbing": "Escalada",
        "dancing": "Dança", "ballet": "Balé", "breakdancing": "Breakdance", "cheerleading": "Animação de torcida",
        "horseback riding": "Hipismo", "polo": "Polo", "fishing": "Pesca", "hunting": "Caça", "skydiving": "Paraquedismo",
        "motor racing": "Automobilismo", "gaming": "Videogame", "wheelchair": "Cadeira de rodas",
    ]
}
