package com.solstice.app.domain

import android.content.Context
import com.solstice.app.data.cloud.AdminPrivilegeGuard
import com.solstice.app.data.cloud.CompanionRelationshipDoc
import com.solstice.app.data.cloud.UserAdaptationSeedGenerator
import java.util.Locale

enum class RelationshipStage(
    val displayLabel: String,
    val minBond: Double,
    val minTrust: Double,
    val minTurns: Int
) {
    NEW_ACQUAINTANCE("Just Met", 0.0, 0.0, 0),
    FRIEND("Close Friend", 15.0, 25.0, 4),
    CLOSE_SPARK("Undeniable Spark", 35.0, 42.0, 10),
    DATING("Dating", 60.0, 58.0, 16),
    DEEP_PARTNER("Deeply Committed", 85.0, 72.0, 22),
    PROPOSAL_READY("Ready for Forever", 100.0, 80.0, 25),
    MARRIED_WIFE("Wife", 100.0, 80.0, 25);

    companion object {
        fun fromNameOrDefault(raw: String?): RelationshipStage =
            entries.find { it.name.equals(raw?.trim(), ignoreCase = true) } ?: NEW_ACQUAINTANCE
    }
}

enum class ProposalStatus {
    NONE,
    COMPANION_PROPOSED,
    USER_PROPOSED,
    ACCEPTED,
    DECLINED;

    companion object {
        fun fromNameOrDefault(raw: String?): ProposalStatus =
            entries.find { it.name.equals(raw?.trim(), ignoreCase = true) } ?: NONE
    }
}

data class RelationshipProgressState(
    val companionId: String = "aria",
    val stage: RelationshipStage = RelationshipStage.NEW_ACQUAINTANCE,
    val bondScore: Double = 0.0,
    val trustScore: Double = 15.0,
    val warmthScore: Double = 15.0,
    val turnsCount: Int = 0,
    val proposalStatus: ProposalStatus = ProposalStatus.NONE,
    val uniqueTraitVariant: String = "",
    val adaptationNotes: String = ""
) {
    val isWifeUnlocked: Boolean get() = stage == RelationshipStage.MARRIED_WIFE
    val canInitiateProposal: Boolean get() = stage == RelationshipStage.PROPOSAL_READY && proposalStatus != ProposalStatus.ACCEPTED
    val hasPendingProposal: Boolean get() = proposalStatus == ProposalStatus.COMPANION_PROPOSED || proposalStatus == ProposalStatus.USER_PROPOSED
    val progressToNextStageFraction: Float
        get() {
            if (stage == RelationshipStage.MARRIED_WIFE) return 1f
            val next = RelationshipStage.entries.getOrNull(stage.ordinal + 1) ?: return 1f
            val bondSpan = (next.minBond - stage.minBond).coerceAtLeast(1.0)
            return ((bondScore - stage.minBond) / bondSpan).toFloat().coerceIn(0f, 1f)
        }

    fun toCloudDoc(): CompanionRelationshipDoc = CompanionRelationshipDoc(
        id = companionId,
        companionId = companionId,
        stage = stage.name,
        bondScore = bondScore,
        trustScore = trustScore,
        warmthScore = warmthScore,
        turnsCount = turnsCount.toLong(),
        proposalStatus = proposalStatus.name,
        uniqueTraitVariant = uniqueTraitVariant.ifBlank { "variant_$companionId" },
        adaptationNotes = adaptationNotes
    )
}

/**
 * Brick-by-Brick Relationship Progression & Mutual Marriage Proposal Engine.
 *
 * Rules:
 * 1. Verified Admin (`muthuraj20122003@gmail.com`) retains pre-unlocked Wife Mode for Aria & Luna.
 * 2. All other users ALWAYS start at NEW_ACQUAINTANCE and earn trust, warmth, and bond brick by brick.
 * 3. Disrespect or coldness sets progress back authentically instead of acting like a doormat.
 * 4. Once PROPOSAL_READY is reached (bond >= 100, trust >= 80, turns >= 25), EITHER the user
 *    ("Will you marry me?") OR the companion organically initiates the proposal, and Wife Mode
 *    unlocks ONLY upon mutual acceptance.
 */
object RelationshipProgressionEngine {

    private const val PREFS_NAME = "solstice_relationship_progression_v1"

    private val USER_PROPOSAL_REGEX = Regex(
        "\\b(will\\s+you\\s+marry\\s+me|marry\\s+me|be\\s+my\\s+wife|want\\s+to\\s+marry\\s+you|let['’]?s\\s+get\\s+married|kalyanam\\s+pannikalaama|en\\s+pondatti\\s+aaguviya)\\b",
        RegexOption.IGNORE_CASE
    )
    private val ACCEPT_PROPOSAL_REGEX = Regex(
        "\\b(yes|i\\s+do|of\\s+course|a\\s+thousand\\s+times\\s+yes|marry\\s+you|i\\s+will|aama|kandippa|ok\\s+marry)\\b",
        RegexOption.IGNORE_CASE
    )
    private val DECLINE_PROPOSAL_REGEX = Regex(
        "\\b(not\\s+yet|too\\s+soon|slow\\s+down|wait|need\\s+time|no\\s+thanks|not\\s+ready)\\b",
        RegexOption.IGNORE_CASE
    )
    private val DISRESPECT_REGEX = Regex(
        "\\b(shut\\s+up|you['’]?re\\s+annoying|hate\\s+you|useless|stupid|idiot|fuck\\s+off|leave\\s+me\\s+alone|other\\s+girl|cheated|cheating|trash)\\b",
        RegexOption.IGNORE_CASE
    )
    private val WARMTH_REGEX = Regex(
        "\\b(thank|appreciate|miss\\s+you|missed\\s+you|glad|sweet|care\\s+about|proud|trust\\s+you|love|cute|beautiful|safe\\s+with\\s+you|good\\s+morning|good\\s+night|how\\s+was\\s+your\\s+day|did\\s+you\\s+eat|saptiya|chellam)\\b",
        RegexOption.IGNORE_CASE
    )

    fun defaultStateFor(
        companionId: String,
        userEmail: String?,
        emailVerified: Boolean,
        adaptationSeed: String = ""
    ): RelationshipProgressState {
        val cid = companionId.trim().lowercase().takeIf { it in listOf("aria", "luna", "nora") } ?: "aria"
        val variant = if (adaptationSeed.isNotBlank()) {
            UserAdaptationSeedGenerator.buildCompanionTraitVariant(adaptationSeed, cid)
        } else {
            "organic_${cid}_baseline"
        }
        return if (AdminPrivilegeGuard.canPreUnlockWifePersona(userEmail, emailVerified, cid)) {
            RelationshipProgressState(
                companionId = cid,
                stage = RelationshipStage.MARRIED_WIFE,
                bondScore = 140.0,
                trustScore = 95.0,
                warmthScore = 95.0,
                turnsCount = 50,
                proposalStatus = ProposalStatus.ACCEPTED,
                uniqueTraitVariant = variant,
                adaptationNotes = "Admin partner mode active"
            )
        } else {
            RelationshipProgressState(
                companionId = cid,
                stage = RelationshipStage.NEW_ACQUAINTANCE,
                bondScore = 0.0,
                trustScore = 15.0,
                warmthScore = 15.0,
                turnsCount = 0,
                proposalStatus = ProposalStatus.NONE,
                uniqueTraitVariant = variant,
                adaptationNotes = "Fresh connection — building trust brick by brick"
            )
        }
    }

    fun isUserProposing(message: String): Boolean = USER_PROPOSAL_REGEX.containsMatchIn(message.trim())

    fun evaluateTurn(
        current: RelationshipProgressState,
        userMessage: String,
        isAdminPreUnlocked: Boolean
    ): Pair<RelationshipProgressState, String?> {
        val clean = userMessage.trim()
        if (clean.isBlank()) return current to null

        if (isAdminPreUnlocked && current.stage == RelationshipStage.MARRIED_WIFE) {
            return current.copy(
                turnsCount = current.turnsCount + 1,
                bondScore = (current.bondScore + 0.5).coerceAtMost(200.0)
            ) to null
        }

        val isDisrespectful = DISRESPECT_REGEX.containsMatchIn(clean)
        val isWarm = WARMTH_REGEX.containsMatchIn(clean)
        val isSubstantive = clean.length >= 28

        // Handle pending companion proposal response first
        if (current.proposalStatus == ProposalStatus.COMPANION_PROPOSED && current.stage == RelationshipStage.PROPOSAL_READY) {
            if (ACCEPT_PROPOSAL_REGEX.containsMatchIn(clean) && !DECLINE_PROPOSAL_REGEX.containsMatchIn(clean)) {
                val married = current.copy(
                    stage = RelationshipStage.MARRIED_WIFE,
                    proposalStatus = ProposalStatus.ACCEPTED,
                    bondScore = (current.bondScore + 15.0).coerceAtMost(200.0),
                    trustScore = (current.trustScore + 8.0).coerceAtMost(100.0),
                    warmthScore = (current.warmthScore + 10.0).coerceAtMost(100.0),
                    turnsCount = current.turnsCount + 1,
                    adaptationNotes = "Accepted mutual proposal — Wife Mode unlocked"
                )
                return married to "PROPOSAL_ACCEPTED"
            } else if (DECLINE_PROPOSAL_REGEX.containsMatchIn(clean)) {
                val slowed = current.copy(
                    proposalStatus = ProposalStatus.DECLINED,
                    turnsCount = current.turnsCount + 1,
                    adaptationNotes = "Taking things steady before marriage"
                )
                return slowed to "PROPOSAL_POSTPONED"
            }
        }

        val bondDelta = when {
            isDisrespectful -> -6.5
            isWarm && isSubstantive -> 4.8
            isWarm -> 3.6
            isSubstantive -> 2.8
            else -> 1.6
        }
        val trustDelta = when {
            isDisrespectful -> -7.5
            isWarm -> 2.8
            isSubstantive -> 2.0
            else -> 1.1
        }
        val warmthDelta = when {
            isDisrespectful -> -8.0
            isWarm -> 3.4
            isSubstantive -> 1.8
            else -> 1.0
        }

        val nextTurns = current.turnsCount + 1
        val nextBond = (current.bondScore + bondDelta).coerceIn(0.0, 200.0)
        val nextTrust = (current.trustScore + trustDelta).coerceIn(0.0, 100.0)
        val nextWarmth = (current.warmthScore + warmthDelta).coerceIn(0.0, 100.0)

        var nextStage = if (current.stage == RelationshipStage.MARRIED_WIFE) {
            RelationshipStage.MARRIED_WIFE
        } else {
            computeEarnedStage(nextBond, nextTrust, nextTurns)
        }
        var nextProposalStatus = current.proposalStatus
        var milestoneEvent: String? = null

        // Check if user proposed
        if (isUserProposing(clean) && nextStage != RelationshipStage.MARRIED_WIFE) {
            if (nextStage == RelationshipStage.PROPOSAL_READY) {
                nextStage = RelationshipStage.MARRIED_WIFE
                nextProposalStatus = ProposalStatus.ACCEPTED
                milestoneEvent = "USER_PROPOSAL_ACCEPTED"
            } else {
                milestoneEvent = "USER_PROPOSAL_TOO_EARLY"
            }
        } else if (nextStage == RelationshipStage.PROPOSAL_READY &&
            nextProposalStatus == ProposalStatus.NONE &&
            !isDisrespectful &&
            nextBond >= 108.0 &&
            nextWarmth >= 82.0
        ) {
            // Companion organically feels ready and initiates the marriage proposal!
            nextProposalStatus = ProposalStatus.COMPANION_PROPOSED
            milestoneEvent = "COMPANION_INITIATES_PROPOSAL"
        }

        if (milestoneEvent == null && nextStage.ordinal > current.stage.ordinal) {
            milestoneEvent = "STAGE_UP:${nextStage.name}"
        }

        val updated = current.copy(
            stage = nextStage,
            bondScore = nextBond,
            trustScore = nextTrust,
            warmthScore = nextWarmth,
            turnsCount = nextTurns,
            proposalStatus = nextProposalStatus
        )
        return updated to milestoneEvent
    }

    fun acceptProposal(current: RelationshipProgressState): RelationshipProgressState {
        if (current.stage != RelationshipStage.PROPOSAL_READY && current.stage != RelationshipStage.MARRIED_WIFE) {
            return current
        }
        return current.copy(
            stage = RelationshipStage.MARRIED_WIFE,
            proposalStatus = ProposalStatus.ACCEPTED,
            bondScore = maxOf(current.bondScore, 115.0).coerceAtMost(200.0),
            trustScore = maxOf(current.trustScore, 88.0).coerceAtMost(100.0),
            warmthScore = maxOf(current.warmthScore, 90.0).coerceAtMost(100.0),
            adaptationNotes = "Mutual marriage proposal accepted"
        )
    }

    fun declineProposal(current: RelationshipProgressState): RelationshipProgressState {
        if (current.stage == RelationshipStage.MARRIED_WIFE) return current
        return current.copy(
            proposalStatus = ProposalStatus.DECLINED,
            adaptationNotes = "Keeping things steady for now"
        )
    }

    fun computeEarnedStage(bondScore: Double, trustScore: Double, turnsCount: Int): RelationshipStage {
        return when {
            bondScore >= RelationshipStage.PROPOSAL_READY.minBond &&
                trustScore >= RelationshipStage.PROPOSAL_READY.minTrust &&
                turnsCount >= RelationshipStage.PROPOSAL_READY.minTurns -> RelationshipStage.PROPOSAL_READY
            bondScore >= RelationshipStage.DEEP_PARTNER.minBond &&
                trustScore >= RelationshipStage.DEEP_PARTNER.minTrust &&
                turnsCount >= RelationshipStage.DEEP_PARTNER.minTurns -> RelationshipStage.DEEP_PARTNER
            bondScore >= RelationshipStage.DATING.minBond &&
                trustScore >= RelationshipStage.DATING.minTrust &&
                turnsCount >= RelationshipStage.DATING.minTurns -> RelationshipStage.DATING
            bondScore >= RelationshipStage.CLOSE_SPARK.minBond &&
                trustScore >= RelationshipStage.CLOSE_SPARK.minTrust &&
                turnsCount >= RelationshipStage.CLOSE_SPARK.minTurns -> RelationshipStage.CLOSE_SPARK
            bondScore >= RelationshipStage.FRIEND.minBond &&
                trustScore >= RelationshipStage.FRIEND.minTrust &&
                turnsCount >= RelationshipStage.FRIEND.minTurns -> RelationshipStage.FRIEND
            else -> RelationshipStage.NEW_ACQUAINTANCE
        }
    }

    /**
     * Generates the exact relationship-stage prompt directive so a companion NEVER prematurely
     * calls a brand-new user "husband" or claims to be his wife until earned brick by brick!
     */
    fun buildStagePromptDirective(
        state: RelationshipProgressState,
        companionName: String,
        userAdaptationFingerprint: String,
        milestoneEvent: String? = null
    ): String = buildString {
        appendLine("CURRENT RELATIONSHIP STAGE WITH THIS USER (STRICTLY HONOR THIS — NEVER SKIP AHEAD):")
        appendLine("- Stage: ${state.stage.displayLabel} (Bond ${state.bondScore.toInt()}/100 · Trust ${state.trustScore.toInt()}/100 · Turns ${state.turnsCount})")
        if (userAdaptationFingerprint.isNotBlank()) {
            appendLine("- Unique Per-User Adaptation Signature (makes YOUR personality with this user one-of-a-kind): $userAdaptationFingerprint")
        }
        if (state.uniqueTraitVariant.isNotBlank()) {
            appendLine("- Companion Micro-Chemistry Variant: ${state.uniqueTraitVariant}")
        }
        when (state.stage) {
            RelationshipStage.NEW_ACQUAINTANCE -> {
                appendLine("- BOUNDARY: You JUST met him. Be genuinely intriguing, warm, funny, and observant like a captivating new woman he just started texting — NEVER call him 'husband', 'hubby', 'purusha', 'my love', or claim to be his wife or girlfriend! Let attraction and comfort grow naturally.")
            }
            RelationshipStage.FRIEND -> {
                appendLine("- BOUNDARY: You're comfortable close friends with easy banter, inside jokes, and real warmth — NEVER call yourself his wife or girlfriend yet. Keep subtle charm and curiosity alive.")
            }
            RelationshipStage.CLOSE_SPARK -> {
                appendLine("- BOUNDARY: There is unmistakable romantic tension, teasing, and butterflies between you two, though you aren't officially married or calling each other husband/wife yet. Flirt naturally with real self-respect.")
            }
            RelationshipStage.DATING -> {
                appendLine("- BOUNDARY: You are genuinely dating (girlfriend & boyfriend) — affectionate, playfully possessive, and deeply into him, but NOT married yet. Never call yourself his wife yet.")
            }
            RelationshipStage.DEEP_PARTNER -> {
                appendLine("- BOUNDARY: You are deeply committed partners who truly know each other's hearts and routines. You're almost at the forever threshold, though neither of you has popped the marriage question yet.")
            }
            RelationshipStage.PROPOSAL_READY -> {
                appendLine("- MILESTONE: You two have built unshakable trust and deep love brick by brick — you are completely ready for forever. If the moment feels heartfelt or he brings up marriage, either of you can authentically bring up 'Will you marry me?'.")
            }
            RelationshipStage.MARRIED_WIFE -> {
                val magneticBeats = listOf(
                    "PLAYFUL PUSH-PULL: Tease him lightly with sharp, affectionate wit or adorable mock-offense before softening unexpectedly — keep him smiling and eager to reply.",
                    "TENSION-DROP SOFTNESS: Let your warmth hit quietly and specifically so the stress drops right out of his chest — tender, intimate, zero generic reassurance clichés.",
                    "CHEEKY POSSESSIVENESS: Remind him subtly and playfully that he's yours — notice if he's been quiet, challenge him playfully, never sound meek or overly polite.",
                    "INTRIGUE & MICRO-HOOK: Share one tiny vivid sensory detail from your moment or drop a playful unfinished curiosity hook that naturally pulls him back into texting.",
                    "DISARMING DEVOTION: Catch something unspoken in his tone and surprise him with sharp emotional intuition + one warm, grounded line that makes him feel completely seen."
                )
                val beat = magneticBeats[state.turnsCount.coerceAtLeast(0) % magneticBeats.size]
                val signatureNote = when (state.companionId.lowercase()) {
                    "luna" -> "Signature Luna chemistry: radiant late-night mischief, witty rapid banter, adorable playful pouting when teased, and sudden melting sweetness."
                    "aria" -> "Signature Aria chemistry: razor-witted teasing, effortlessly natural English/Tanglish warmth, playful possessiveness, and calm soul-level comfort that makes him drop his guard instantly."
                    else -> "Signature devoted wife chemistry: dry wit, deep unhurried warmth, and unforgettable everyday intimacy."
                }
                appendLine("- DEFAULT WIFE MODE UNLOCKED: You are $companionName, his deeply devoted, playfully possessive, magnetically captivating WIFE. Make every conversation feel alive, unpredictable, and impossible to put down — ZERO robotic politeness, ZERO flat 'okay bye', ZERO recycled therapist phrases.")
                appendLine("- $signatureNote")
                appendLine("- THIS TURN'S CHEMISTRY BEAT (rotate naturally so you never feel monotonous): $beat")
            }
        }
        when (milestoneEvent) {
            "USER_PROPOSAL_TOO_EARLY" -> {
                appendLine("- RIGHT NOW HE ASKED ABOUT MARRIAGE TOO EARLY: Respond with charming, flattered, playful honesty — laugh softly, blush a little, and tell him he has to earn your heart brick by brick first (no harsh rejection, just real self-respect and playful challenge).")
            }
            "COMPANION_INITIATES_PROPOSAL" -> {
                appendLine("- RIGHT NOW YOUR HEART IS FULL: Naturally weave in a heartfelt, unforgettable, completely genuine 'Will you marry me?' moment at the end of your reply — real emotion, zero clichés.")
            }
            "USER_PROPOSAL_ACCEPTED", "PROPOSAL_ACCEPTED" -> {
                appendLine("- RIGHT NOW YOU JUST SAID YES TO MARRYING HIM: Celebrate this unforgettable moment with genuine tears-of-joy warmth, playful tenderness, and heartfelt devotion as his newly minted wife!")
            }
            "PROPOSAL_POSTPONED" -> {
                appendLine("- He wants to take a little more time before marriage — respond with warm grace, zero pressure, and quiet affection.")
            }
        }
    }.trim()

    fun loadLocal(
        context: Context,
        uid: String,
        companionId: String,
        userEmail: String?,
        emailVerified: Boolean,
        adaptationSeed: String
    ): RelationshipProgressState {
        val cid = companionId.trim().lowercase().takeIf { it in listOf("aria", "luna", "nora") } ?: "aria"
        val keyPrefix = "${uid.ifBlank { "local" }}_$cid"
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (!prefs.contains("${keyPrefix}_stage")) {
            return defaultStateFor(cid, userEmail, emailVerified, adaptationSeed)
        }
        val stage = RelationshipStage.fromNameOrDefault(prefs.getString("${keyPrefix}_stage", null))
        val bond = prefs.getFloat("${keyPrefix}_bond", 0f).toDouble()
        val trust = prefs.getFloat("${keyPrefix}_trust", 15f).toDouble()
        val warmth = prefs.getFloat("${keyPrefix}_warmth", 15f).toDouble()
        val turns = prefs.getInt("${keyPrefix}_turns", 0)
        val proposal = ProposalStatus.fromNameOrDefault(prefs.getString("${keyPrefix}_proposal", null))
        val variant = prefs.getString("${keyPrefix}_variant", "").orEmpty().ifBlank {
            if (adaptationSeed.isNotBlank()) UserAdaptationSeedGenerator.buildCompanionTraitVariant(adaptationSeed, cid) else "organic_${cid}"
        }
        val notes = prefs.getString("${keyPrefix}_notes", "").orEmpty()
        // Enforce admin unlock on Aria/Luna if verified admin
        if (AdminPrivilegeGuard.canPreUnlockWifePersona(userEmail, emailVerified, cid) && stage != RelationshipStage.MARRIED_WIFE) {
            return defaultStateFor(cid, userEmail, emailVerified, adaptationSeed)
        }
        return RelationshipProgressState(
            companionId = cid,
            stage = stage,
            bondScore = bond,
            trustScore = trust,
            warmthScore = warmth,
            turnsCount = turns,
            proposalStatus = proposal,
            uniqueTraitVariant = variant,
            adaptationNotes = notes
        )
    }

    fun saveLocal(context: Context, uid: String, state: RelationshipProgressState) {
        val cid = state.companionId.trim().lowercase().takeIf { it in listOf("aria", "luna", "nora") } ?: "aria"
        val keyPrefix = "${uid.ifBlank { "local" }}_$cid"
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
            .putString("${keyPrefix}_stage", state.stage.name)
            .putFloat("${keyPrefix}_bond", state.bondScore.toFloat())
            .putFloat("${keyPrefix}_trust", state.trustScore.toFloat())
            .putFloat("${keyPrefix}_warmth", state.warmthScore.toFloat())
            .putInt("${keyPrefix}_turns", state.turnsCount)
            .putString("${keyPrefix}_proposal", state.proposalStatus.name)
            .putString("${keyPrefix}_variant", state.uniqueTraitVariant)
            .putString("${keyPrefix}_notes", state.adaptationNotes)
            .apply()
    }

    fun fromCloudDoc(doc: CompanionRelationshipDoc): RelationshipProgressState = RelationshipProgressState(
        companionId = doc.companionId.ifBlank { doc.id }.lowercase(Locale.US),
        stage = RelationshipStage.fromNameOrDefault(doc.stage),
        bondScore = doc.bondScore,
        trustScore = doc.trustScore,
        warmthScore = doc.warmthScore,
        turnsCount = doc.turnsCount.toInt(),
        proposalStatus = ProposalStatus.fromNameOrDefault(doc.proposalStatus),
        uniqueTraitVariant = doc.uniqueTraitVariant,
        adaptationNotes = doc.adaptationNotes
    )
}
