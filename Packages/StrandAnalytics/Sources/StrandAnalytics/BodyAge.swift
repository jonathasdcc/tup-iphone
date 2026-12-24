import Foundation

/// Body age as it is shown in Trends: `VitalityEngine`'s factors over a month, plus time in the heart zones
/// and logged strength work, each turned into years. A comparison with averages, never a medical age.
/// Twin of the Kotlin `BodyAge`.
public enum BodyAge {

    /// A factor in years: negative takes years off.
    public struct Factor: Equatable, Sendable {
        public let key: String
        public let years: Double
    }

    public struct Result: Equatable, Sendable {
        public let real: Double
        public let body: Double
        public let factors: [Factor]
        public var delta: Double { body - real }
    }

    /// Weekly strong minutes an average adult gets; the reference the zones are read against.
    public static let zonesReference = 75.0
    public static let zonesCap = 225.0
    public static let strengthReference = 20.0
    public static let strengthCap = 60.0

    public static func compute(_ inputs: VitalityEngine.Inputs, strongPerWeek: Double?, strengthPerWeek: Double?) -> Result? {
        if inputs.chronoAge <= 0 { return nil }
        let base = VitalityEngine.contributions(inputs)
        if base.count < VitalityEngine.minFactors { return nil }
        var ln = base.map { ($0.key, $0.lnHazard) }
        // Meeting the weekly goal goes with about a fifth lower risk than doing nothing.
        if let s = strongPerWeek { ln.append(("zones", (zonesReference - min(zonesCap, max(0, s))) / 75.0 * 0.10)) }
        // Half an hour to an hour of strength a week goes with a 10 to 15 % lower risk; more adds little.
        if let s = strengthPerWeek { ln.append(("strength", (strengthReference - min(strengthCap, max(0, s))) / 40.0 * 0.10)) }
        // The inputs overlap (a fit heart also beats slower), so together they count for three quarters.
        let factors = ln.map { Factor(key: $0.0, years: $0.1 * VitalityEngine.overlapShrink / VitalityEngine.lnHazardPerYear) }
        let body = min(VitalityEngine.maxBodyAge, max(VitalityEngine.minBodyAge, inputs.chronoAge + factors.reduce(0) { $0 + $1.years }))
        return Result(real: inputs.chronoAge, body: body, factors: factors)
    }

    /// VO2 max of an average person of this age and sex, on the same formula the app estimates with.
    public static func expectedVo2max(age: Double, sex: String, waistCm: Double) -> Double {
        FitnessAgeEngine.estimateVO2max(age: age, sex: sex, waistCm: waistCm, restingHR: FitnessAgeEngine.restingHRReference, paIndex: FitnessAgeEngine.paiReference)
    }
}
