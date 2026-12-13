package com.solstice.app.domain

enum class RehabPhase(
    val id: String,
    val title: String,
    val weeksLabel: String,
    val romTarget: String
) {
    IMMOBILIZATION("IMMOBILIZATION", "Protection & Gentle Mobility", "Weeks 0–2", "0–30% ROM"),
    EARLY_MOTION("EARLY_MOTION", "Early Active-Assisted Motion", "Weeks 2–6", "30–60% ROM"),
    STRENGTHENING("STRENGTHENING", "Progressive Strengthening", "Weeks 6–12", "60–90% ROM"),
    RETURN_TO_ACTIVITY("RETURN_TO_ACTIVITY", "Return to Full Function", "Weeks 12+", "90–100% ROM")
}

data class RehabExercise(
    val id: String,
    val name: String,
    val cue: String,
    val holdSeconds: Int,
    val reps: Int,
    val isMicroFallback: Boolean = false
)

enum class PainGuardrailStatus(val title: String, val guidance: String) {
    SAFE(
        "Safe to Proceed (VAS 0–3)",
        "Mild stiffness is normal. Move smoothly within pain-free range and breathe steadily."
    ),
    CAUTION(
        "Reduce Load 50% (VAS 4–6)",
        "Moderate discomfort detected. Cut hold time and reps in half; switch to gentle mobility only."
    ),
    HARD_STOP(
        "Hard Stop — Protect Fracture (VAS 7–10)",
        "High pain signal. Exercise module paused for your safety. Rest, elevate/ice if advised, and check in with your orthopedist/PT."
    )
}

object FractureRehabEngine {

    fun evaluatePainGuardrail(vas: Int): PainGuardrailStatus = when {
        vas <= 3 -> PainGuardrailStatus.SAFE
        vas <= 6 -> PainGuardrailStatus.CAUTION
        else -> PainGuardrailStatus.HARD_STOP
    }

    fun exercisesFor(phase: RehabPhase, microFallback: Boolean): List<RehabExercise> {
        if (microFallback) {
            return listOf(
                RehabExercise(
                    id = "micro_breath",
                    name = "Diaphragmatic Parasympathetic Breathing",
                    cue = "Lie down or sit supported. Slow 4s inhale into ribs, 6s gentle exhale to lower cortisol.",
                    holdSeconds = 60,
                    reps = 1,
                    isMicroFallback = true
                ),
                RehabExercise(
                    id = "micro_chin",
                    name = "Cervical Retraction (Chin Tucks)",
                    cue = "Gently glide head straight back to relieve desk/all-nighter neck strain.",
                    holdSeconds = 5,
                    reps = 5,
                    isMicroFallback = true
                ),
                RehabExercise(
                    id = "micro_shoulder",
                    name = "Uninjured Shoulder & Scapular Rolls",
                    cue = "Slow circular rolls backward to open chest posture without loading fracture site.",
                    holdSeconds = 20,
                    reps = 2,
                    isMicroFallback = true
                ),
                RehabExercise(
                    id = "micro_thoracic",
                    name = "Seated Cat-Cow Thoracic Mobility",
                    cue = "Gentle spinal arch and round to restore circulation after long hours.",
                    holdSeconds = 8,
                    reps = 5,
                    isMicroFallback = true
                ),
                RehabExercise(
                    id = "micro_adjacent",
                    name = "Gentle Adjacent Joint Wiggles",
                    cue = "Tiny pain-free finger/toe pumps to stimulate venous return and bone healing.",
                    holdSeconds = 30,
                    reps = 2,
                    isMicroFallback = true
                )
            )
        }

        return when (phase) {
            RehabPhase.IMMOBILIZATION -> listOf(
                RehabExercise("imm_1", "Distal Finger / Toe Pumps", "Gentle rhythmic movement below fracture site to reduce swelling.", 30, 3),
                RehabExercise("imm_2", "Elevation & Diaphragmatic Breathing", "Elevate limb comfortably above heart level while breathing deeply.", 60, 2),
                RehabExercise("imm_3", "Uninjured Side Posture Reset", "Gentle scapular squeeze and neck lengthening.", 10, 5)
            )
            RehabPhase.EARLY_MOTION -> listOf(
                RehabExercise("early_1", "Active-Assisted Range of Motion", "Use your uninjured limb to gently guide the healing joint through pain-free arc.", 5, 8),
                RehabExercise("early_2", "Sub-Maximal Isometric Holds", "Light 20% muscle activation without moving the joint; keep breathing.", 5, 5),
                RehabExercise("early_3", "Pendulum / Gravity-Assisted Swings", "Let gravity gently decompress the joint in small relaxed circles.", 30, 2),
                RehabExercise("early_4", "Scar & Soft-Tissue Gentle Desensitization", "Light circular massage around healed incision (only if fully closed & cleared).", 45, 1)
            )
            RehabPhase.STRENGTHENING -> listOf(
                RehabExercise("str_1", "30% MVC Isometric Endurance Holds", "Steady controlled hold against light resistance; stop immediately if VAS > 3.", 10, 8),
                RehabExercise("str_2", "Full-Arc Controlled Active Mobility", "Smooth 3-second tempo through 60–90% functional range.", 6, 10),
                RehabExercise("str_3", "Light Resistance Band / Towel Press", "Controlled concentric + slow eccentric return.", 8, 10),
                RehabExercise("str_4", "Proprioception & Balance Reset", "Gentle weight-bearing awareness or surface tracking.", 30, 3)
            )
            RehabPhase.RETURN_TO_ACTIVITY -> listOf(
                RehabExercise("ret_1", "Progressive Functional Loading", "Multi-planar controlled strength work restoring symmetry with uninjured side.", 10, 10),
                RehabExercise("ret_2", "End-Range Mobility Maintenance", "Hold comfortable end-range stretch to keep joint supple.", 20, 4),
                RehabExercise("ret_3", "Full-Body Posture & Core Integration", "Integrate healed limb into daily ergonomic and athletic movement.", 30, 3)
            )
        }
    }
}
