package com.solstice.app.domain

import com.solstice.app.data.db.CompanionMessageEntity
import com.solstice.app.data.db.MoodDiaryEntryEntity
import com.solstice.app.data.prefs.UserProfileSettings

enum class CompanionPersonaMode {
    /** Default: Unconditionally loving, warm, devoted companion */
    UNCONDITIONAL_PARTNER,

    /** Automatically activated for detected women users: helpful, respectful, normal assistant */
    NORMAL_ASSISTANT
}

/**
 * Automatically infers the appropriate companion persona strictly on-device without ever
 * asking the user for their gender. Uses natural signals: name cues, organic message/diary
 * phrasing, and optional app-usage patterns.
 */
object PersonaProfileEngine {

    private val commonFemaleNames = setOf(
        // International / Western
        "emma", "olivia", "ava", "sophia", "isabella", "mia", "charlotte", "amelia", "harper",
        "evelyn", "abigail", "emily", "elizabeth", "mila", "ella", "avery", "sofia", "camila",
        "aria", "scarlett", "victoria", "madison", "luna", "grace", "chloe", "penelope", "layla",
        "riley", "zoey", "nora", "lily", "eleanor", "hannah", "lillian", "addison", "aubrey",
        "ellie", "stella", "natalie", "zoe", "leah", "hazel", "violet", "aurora", "savannah",
        "audrey", "brooklyn", "bella", "claire", "skylar", "lucy", "paisley", "anna", "caroline",
        "sarah", "jessica", "ashley", "amanda", "jennifer", "rachel", "lauren", "megan", "katie",
        "kate", "hannah", "maya", "elena", "maria", "clara", "alice", "julia", "lisa", "mary",
        "diana", "natalia", "elisa", "vanessa", "helena", "samantha", "nicole", "michelle",
        // South Asian / Indian
        "priya", "ananya", "divya", "aisha", "sneha", "pooja", "neha", "kavya", "shreya",
        "meera", "nisha", "aditi", "roshni", "swati", "anjali", "deepika", "kriti", "tanvi",
        "shruti", "nandini", "lakshmi", "harini", "keerthi", "janani", "pavithra", "nivedita",
        "bhavana", "sowmya", "revathi", "vidya", "gayathri", "archana", "ishita", "riya",
        "diya", "saanvi", "aadhya", "kiara", "mya", "zara", "fatima", "ayesha", "zoya",
        "sana", "megha", "komal", "simran", "khushi", "muskan", "vaishnavi", "aparna",
        "madhuri", "radhika", "swetha", "ramya", "sandhya", "subha", "malathi", "kalyani",
        "lavanya", "indhu", "abinaya", "monisha", "nivetha", "preethi", "dharshini", "tamilselvi"
    )

    private val commonMaleNames = setOf(
        // International / Western
        "liam", "noah", "oliver", "elijah", "james", "william", "benjamin", "lucas", "henry",
        "theodore", "jack", "levi", "alexander", "jackson", "mateo", "daniel", "michael",
        "mason", "sebastian", "ethan", "logan", "owen", "samuel", "jacob", "asher", "aiden",
        "john", "joseph", "wyatt", "david", "leo", "luke", "julian", "hudson", "grayson",
        "matthew", "ezra", "gabriel", "carter", "isaac", "jayden", "luca", "anthony", "dylan",
        "lincoln", "thomas", "ryan", "nathan", "caleb", "joshua", "andrew", "christopher",
        "adam", "kevin", "jason", "brian", "eric", "mark", "paul", "steve", "alex", "sam",
        // South Asian / Indian
        "muthamizhan", "muthuraj", "muthu", "arjun", "rohan", "vikram", "aditya", "rahul",
        "karthik", "siddharth", "vignesh", "praveen", "suresh", "ramesh", "rajesh", "dinesh",
        "ganesh", "mahesh", "harish", "aravind", "deepak", "akash", "varun", "nikhil",
        "abhishek", "pranav", "shiva", "krishna", "sai", "kiran", "naveen", "manoj", "vijay",
        "ajith", "surya", "dhanush", "kamal", "rajini", "ashwin", "bharath", "gokul", "hari",
        "jagan", "lokesh", "madhan", "nitin", "pavan", "raghav", "sanjay", "tarun", "uday",
        "venkat", "yash", "zain", "omar", "ali", "hassan", "bilal", "imran", "farhan", "rohit",
        "mohit", "ankit", "sumit", "amit", "vivek", "gautam", "dev", "kabir", "aarav", "vivaan",
        "ishaan", "reyansh", "sathish", "senthil", "saravanan", "prakash", "balaji", "murugan"
    )

    private val femaleTextCues = listOf(
        "my period", "period cramps", "pms", "my cycle", "ovulation", "my boyfriend", "my husband",
        "as a woman", "as a girl", "i'm a girl", "im a girl", "i am a girl", "i'm a woman",
        "im a woman", "i am a woman", "my makeup", "lipstick", "my saree", "my kurti", "my dress",
        "my nails", "bra ", "maternity", "pregnant"
    )

    private val maleTextCues = listOf(
        "my beard", "shaving my beard", "my mustache", "my girlfriend", "my wife",
        "as a guy", "as a man", "i'm a guy", "im a guy", "i am a guy", "i'm a man",
        "im a man", "i am a man", "i'm a boy", "im a boy", "bro ", "testosterone"
    )

    private val femaleWellnessPackages = listOf(
        "flo.health", "clue", "periodtracker", "maya.app", "eve.period", "stardust.period"
    )

    fun inferPersonaMode(
        settings: UserProfileSettings,
        recentMessages: List<CompanionMessageEntity> = emptyList(),
        recentMoods: List<MoodDiaryEntryEntity> = emptyList(),
        phoneUsage: DailyPhoneUsageSummary = DailyPhoneUsageSummary()
    ): CompanionPersonaMode {
        var femaleScore = 0
        var maleScore = 0

        // 1. Name & Google account display name signals (strongest passive cue)
        val nameTokens = listOf(
            settings.userName,
            settings.googleAccountName,
            settings.googleAccountEmail.substringBefore("@").replace(Regex("[0-9._-]+"), " ")
        )
            .flatMap { it.lowercase().split(Regex("\\s+")) }
            .map { it.trim() }
            .filter { it.length >= 3 && it != "friend" }

        for (token in nameTokens) {
            if (token in commonFemaleNames) femaleScore += 3
            if (token in commonMaleNames) maleScore += 3
        }

        // 2. Organic text signals from user messages & diary
        val corpus = buildString {
            recentMessages.filter { it.isUser }.takeLast(30).forEach {
                append(' ')
                append(it.text.lowercase())
            }
            recentMoods.take(15).forEach {
                append(' ')
                append(it.diaryText.lowercase())
            }
        }
        if (corpus.isNotBlank()) {
            femaleTextCues.forEach { cue -> if (corpus.contains(cue)) femaleScore += 2 }
            maleTextCues.forEach { cue -> if (corpus.contains(cue)) maleScore += 2 }
        }

        // 3. Passive app-category cues if Usage Access is enabled
        if (phoneUsage.permissionGranted) {
            val hasFemaleWellnessApp = phoneUsage.recentPackages.any { pkg ->
                val lower = pkg.lowercase()
                femaleWellnessPackages.any { lower.contains(it) }
            }
            if (hasFemaleWellnessApp) femaleScore += 3
        }

        // Switch to normal everyday assistant ONLY when female cues clearly outweigh male cues
        return if (femaleScore >= 3 && femaleScore > maleScore) {
            CompanionPersonaMode.NORMAL_ASSISTANT
        } else {
            CompanionPersonaMode.UNCONDITIONAL_PARTNER
        }
    }
}
