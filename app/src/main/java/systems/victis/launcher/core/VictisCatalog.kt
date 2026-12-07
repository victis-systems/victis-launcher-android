package systems.victis.launcher.core

/**
 * The free Victis apps a person can choose to add to their phone. Nothing here comes with the launcher:
 * Get opens the app's own download on victis.systems in the phone's browser, so the launcher itself still
 * needs no internet permission and installs nothing.
 *
 * Only public Victis apps belong here: a download or a web version on victis.systems, and public code.
 *
 * To take an app off the shelf, delete its VictisApp(...) entry below. To add one, copy an entry.
 * Nothing else needs changing: the screen, the tests and the emulator check all read this list.
 */
object VictisCatalog {

    enum class Group(val title: String) {
        ALL_IN_ONE("All in one"),
        MONEY("Money, work and home"),
        HEALTH("Health and care"),
        EVERYDAY("Everyday"),
    }

    data class VictisApp(
        val name: String,
        /** The Android package, used only to see whether it's already on the phone. */
        val packageName: String,
        val about: String,
        val group: Group,
        /** The APK on victis.systems, or for a web-only app its web version. */
        val download: String,
        /** The app's own page, to read more before getting it. */
        val page: String,
        /** No APK yet: Get opens the web version, which the browser can add to the home screen. */
        val webOnly: Boolean = false,
    )

    private const val SITE = "https://victis.systems"

    val apps: List<VictisApp> = listOf(
        VictisApp("Victis Life", "systems.victis.life",
            "Budget, bills, habits, meals, workouts, sleep and water in one simple app.",
            Group.ALL_IN_ONE, "$SITE/apk/victis-life.apk", "$SITE/life/victis-life/"),

        VictisApp("Budget Life", "systems.victis.budgetlife",
            "Bills, spending and what's left this month. Never links to a bank.",
            Group.MONEY, "$SITE/apk/budget-life.apk", "https://budget-life.victis.systems/"),
        VictisApp("Payday Life", "systems.victis.paydaylife",
            "Log shifts, breaks, overtime and tips, and see your next paycheck and the bills before it.",
            Group.MONEY, "$SITE/apk/payday-life.apk", "https://payday-life.victis.systems/"),
        VictisApp("Job Hunt Life", "systems.victis.jobhuntlife",
            "Track every job you apply for, build a resume with simple forms, and write cover letters. Works offline.",
            Group.MONEY, "https://job-hunt-life.victis.systems/", "https://job-hunt-life.victis.systems/", webOnly = true),
        VictisApp("Home and Warranty Life", "systems.victis.homewarrantylife",
            "A photo, receipt and warranty date for each thing you own, with a reminder before it runs out.",
            Group.MONEY, "$SITE/apk/home-warranty-life.apk", "https://home-warranty-life.victis.systems/"),

        VictisApp("Workout Life", "systems.victis.workoutlife",
            "A simple exercise log with streaks, a circuit timer and short notes.",
            Group.HEALTH, "$SITE/apk/workout-life.apk", "https://workout-life.victis.systems/"),
        VictisApp("Nutrition Life", "systems.victis.nutritionlife",
            "Describe a meal in your own words and get a rough count of calories, protein, carbs and fat.",
            Group.HEALTH, "$SITE/apk/nutrition-life.apk", "https://nutrition-life.victis.systems/"),
        VictisApp("Rest Life", "systems.victis.restlife",
            "Your rest from when the screen is off, with bed mode and a gentle alarm.",
            Group.HEALTH, "$SITE/apk/rest-life.apk", "https://rest-life.victis.systems/"),
        VictisApp("Doctor Visit Life", "systems.victis.doctorvisitlife",
            "Track symptoms, mood, medicines and questions, and take a one-page summary to the doctor.",
            Group.HEALTH, "$SITE/apk/doctor-visit-life.apk", "https://doctor-visit-life.victis.systems/"),
        VictisApp("Caregiver Life", "systems.victis.caregiverlife",
            "A shared care log for medicines, doses, notes and appointments, passed between family phones by QR code.",
            Group.HEALTH, "$SITE/apk/caregiver-life.apk", "https://caregiver-life.victis.systems/"),

        VictisApp("Pet Life", "systems.victis.petlife",
            "Feeding, medicines, vet visits and vaccines for each pet, with reminders.",
            Group.EVERYDAY, "$SITE/apk/pet-life.apk", "https://pet-life.victis.systems/"),
        VictisApp("Bus Life", "systems.victis.buslife",
            "Load your city's bus timetable once, then see the next bus at any stop with no signal.",
            Group.EVERYDAY, "$SITE/apk/bus-life.apk", "https://bus-life.victis.systems/"),
        VictisApp("Plant Care Life", "systems.victis.plantcare",
            "Watering reminders for houseplants that change with the seasons.",
            Group.EVERYDAY, "$SITE/apk/plant-care-life.apk", "$SITE/free/plant-care/"),
        VictisApp("Dash Cam Life", "systems.victis.dashcam",
            "Turns your phone into a dash cam that records in a loop and keeps the moments around a bump or a tap.",
            Group.EVERYDAY, "$SITE/apk/dash-cam-life.apk", "$SITE/free/dash-cam/"),
    )

    /** Where all of them are listed, for a phone with no browser that can open a link. */
    const val LIST_PAGE = "$SITE/life/"

    fun grouped(): List<Pair<Group, List<VictisApp>>> =
        Group.values().map { g -> g to apps.filter { it.group == g } }.filter { it.second.isNotEmpty() }
}
