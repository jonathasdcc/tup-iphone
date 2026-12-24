import Foundation
import WhoopStore

/// A muscle group as the Training tab shows it: the unit sets are counted in.
public enum MuscleGroup: String, CaseIterable, Codable, Sendable {
    case chest = "CHEST", back = "BACK", shoulders = "SHOULDERS", biceps = "BICEPS", triceps = "TRICEPS", abs = "ABS", glutes = "GLUTES", quads = "QUADS", hamstrings = "HAMSTRINGS", calves = "CALVES", traps = "TRAPS", lowerBack = "LOWER_BACK", forearms = "FOREARMS", adductors = "ADDUCTORS", hips = "HIPS", shins = "SHINS"

    /// The text's key in the app's string table.
    public var label: String {
        switch self {
        case .chest: return "tuup_gym_g_chest"
        case .back: return "tuup_gym_g_back"
        case .shoulders: return "tuup_gym_g_shoulders"
        case .biceps: return "tuup_gym_g_biceps"
        case .triceps: return "tuup_gym_g_triceps"
        case .abs: return "tuup_gym_g_abs"
        case .glutes: return "tuup_gym_g_glutes"
        case .quads: return "tuup_gym_g_quads"
        case .hamstrings: return "tuup_gym_g_hamstrings"
        case .calves: return "tuup_gym_g_calves"
        case .traps: return "tuup_gym_g_traps"
        case .lowerBack: return "tuup_gym_g_lower_back"
        case .forearms: return "tuup_gym_g_forearms"
        case .adductors: return "tuup_gym_g_adductors"
        case .hips: return "tuup_gym_g_hips"
        case .shins: return "tuup_gym_g_shins"
        }
    }

    /// Shown as a filter of the exercise list.
    public var filter: Bool { self != .hips && self != .shins }

    /// The ten groups the weekly goal is set for. The rest is counted and shown, but never "missing".
    public static let withGoal: [MuscleGroup] = [.chest, .back, .shoulders, .biceps, .triceps, .abs, .glutes, .quads, .hamstrings, .calves]
}

/// The exercise database's own muscle names, and where each one goes on screen, on the body and in storage.
public enum Muscle: String, CaseIterable, Codable, Sendable {
    case pecs = "pectoralis_major"
    case lats = "latissimus_dorsi"
    case rhomboids = "rhomboids"
    case cuff = "infraspinatus_teres_minor"
    case trapezius = "trapezius"
    case frontDelt = "anterior_deltoid"
    case sideDelt = "lateral_deltoid"
    case supraspinatus = "supraspinatus"
    case rearDelt = "posterior_deltoid"
    case biceps = "biceps_brachii"
    case brachialis = "brachialis"
    case triceps = "triceps_brachii"
    case forearmFlexors = "forearm_flexors"
    case forearmExtensors = "forearm_extensors"
    case brachioradialis = "brachioradialis"
    case forearms = "forearms"
    case rectus = "rectus_abdominis"
    case transverse = "transverse_abdominis"
    case obliques = "obliques"
    case erectors = "erector_spinae"
    case quadratus = "quadratus_lumborum"
    case gluteMax = "gluteus_maximus"
    case gluteMed = "gluteus_medius"
    case abductors = "abductors"
    case quadriceps = "quadriceps"
    case hamstrings = "hamstrings"
    case adductors = "adductors"
    case gastrocnemius = "gastrocnemius"
    case soleus = "soleus"
    case hipFlexors = "hip_flexors"
    case tibialis = "tibialis_anterior"

    private var facts: (group: MuscleGroup, region: String, label: String, stored: LiftMuscle?) {
        switch self {
        case .pecs: return (.chest, "chest", "tuup_gym_g_chest", .chest)
        case .lats: return (.back, "upperBack", "tuup_gym_g_back", .lats)
        case .rhomboids: return (.back, "upperBack", "tuup_gym_g_back", .upperBack)
        case .cuff: return (.back, "upperBack", "tuup_gym_g_back", .upperBack)
        case .trapezius: return (.traps, "traps", "tuup_gym_g_traps", .traps)
        case .frontDelt: return (.shoulders, "shoulders", "tuup_gym_m_delt_front", .frontDelts)
        case .sideDelt: return (.shoulders, "shoulders", "tuup_gym_m_delt_side", .sideDelts)
        case .supraspinatus: return (.shoulders, "shoulders", "tuup_gym_m_delt_side", .sideDelts)
        case .rearDelt: return (.shoulders, "shoulders", "tuup_gym_m_delt_rear", .rearDelts)
        case .biceps: return (.biceps, "biceps", "tuup_gym_g_biceps", .biceps)
        case .brachialis: return (.biceps, "biceps", "tuup_gym_g_biceps", .biceps)
        case .triceps: return (.triceps, "triceps", "tuup_gym_g_triceps", .triceps)
        case .forearmFlexors: return (.forearms, "forearms", "tuup_gym_g_forearms", .forearms)
        case .forearmExtensors: return (.forearms, "forearms", "tuup_gym_g_forearms", .forearms)
        case .brachioradialis: return (.forearms, "forearms", "tuup_gym_g_forearms", .forearms)
        case .forearms: return (.forearms, "forearms", "tuup_gym_g_forearms", .forearms)
        case .rectus: return (.abs, "abdominals", "tuup_gym_g_abs", .abs)
        case .transverse: return (.abs, "abdominals", "tuup_gym_g_abs", .abs)
        case .obliques: return (.abs, "obliques", "tuup_gym_m_obliques", .obliques)
        case .erectors: return (.lowerBack, "lowerBack", "tuup_gym_g_lower_back", .lowerBack)
        case .quadratus: return (.lowerBack, "lowerBack", "tuup_gym_g_lower_back", .lowerBack)
        case .gluteMax: return (.glutes, "glutes", "tuup_gym_g_glutes", .glutes)
        case .gluteMed: return (.glutes, "glutes", "tuup_gym_g_glutes", .glutes)
        case .abductors: return (.glutes, "glutes", "tuup_gym_g_glutes", .abductors)
        case .quadriceps: return (.quads, "quadriceps", "tuup_gym_g_quads", .quads)
        case .hamstrings: return (.hamstrings, "hamstrings", "tuup_gym_g_hamstrings", .hamstrings)
        case .adductors: return (.adductors, "adductors", "tuup_gym_g_adductors", .adductors)
        case .gastrocnemius: return (.calves, "calves", "tuup_gym_g_calves", .calves)
        case .soleus: return (.calves, "calves", "tuup_gym_g_calves", .calves)
        case .hipFlexors: return (.hips, "adductors", "tuup_gym_g_hips", nil)
        case .tibialis: return (.shins, "shins", "tuup_gym_g_shins", nil)
        }
    }

    public var group: MuscleGroup { facts.group }
    /// The part of the drawn body.
    public var region: String { facts.region }
    public var label: String { facts.label }
    public var stored: LiftMuscle? { facts.stored }
}
