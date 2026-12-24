package com.noop.analytics

/**
 * Body age as it is shown in Trends: [VitalityEngine]'s factors over a month, plus time in the heart zones
 * and logged strength work, each turned into years. A comparison with averages, never a medical age.
 */
object BodyAge {

    /** A factor in years: negative takes years off. */
    data class Factor(val key: String, val years: Double)

    data class Result(val real: Double, val body: Double, val factors: List<Factor>) {
        val delta: Double get() = body - real
    }

    /** Weekly strong minutes an average adult gets; the reference the zones are read against. */
    const val zonesReference = 75.0
    const val zonesCap = 225.0
    const val strengthReference = 20.0
    const val strengthCap = 60.0

    private const val lnHazardPerYear = 0.6931471805599453 / 8.0
    /** The inputs overlap (a fit heart also beats slower), so together they count for three quarters. */
    private const val overlap = 0.75

    fun compute(inputs: VitalityEngine.Inputs, strongPerWeek: Double?, strengthPerWeek: Double?): Result? {
        if (inputs.chronoAge <= 0) return null
        val base = VitalityEngine.contributions(inputs)
        if (base.size < VitalityEngine.minFactors) return null
        val ln = base.map { it.key to it.lnHazard }.toMutableList()
        // Meeting the weekly goal goes with about a fifth lower risk than doing nothing.
        strongPerWeek?.let { ln += "zones" to (zonesReference - it.coerceIn(0.0, zonesCap)) / 75.0 * 0.10 }
        // Half an hour to an hour of strength a week goes with a 10 to 15 % lower risk; more adds little.
        strengthPerWeek?.let { ln += "strength" to (strengthReference - it.coerceIn(0.0, strengthCap)) / 40.0 * 0.10 }
        val factors = ln.map { (k, v) -> Factor(k, v * overlap / lnHazardPerYear) }
        val body = (inputs.chronoAge + factors.sumOf { it.years }).coerceIn(VitalityEngine.minBodyAge, VitalityEngine.maxBodyAge)
        return Result(inputs.chronoAge, body, factors)
    }

    /** VO2 max of an average person of this age and sex, on the same formula the app estimates with. */
    fun expectedVo2max(age: Double, sex: String, waistCm: Double): Double =
        FitnessAgeEngine.estimateVO2max(age, sex, waistCm, FitnessAgeEngine.restingHRReference, FitnessAgeEngine.paiReference)
}
