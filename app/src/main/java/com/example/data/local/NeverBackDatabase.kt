package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class NeverBackTypeConverters {
    @TypeConverter
    fun fromReportStatus(value: CommitmentReportStatus): String = value.name

    @TypeConverter
    fun toReportStatus(value: String): CommitmentReportStatus =
        CommitmentReportStatus.entries.firstOrNull { it.name == value } ?: CommitmentReportStatus.UNSURE_OR_SKIPPED

    @TypeConverter
    fun fromCategoryType(value: MessageCategoryType): String = value.name

    @TypeConverter
    fun toCategoryType(value: String): MessageCategoryType =
        MessageCategoryType.entries.firstOrNull { it.name == value } ?: MessageCategoryType.CUSTOM

    @TypeConverter
    fun fromIndependenceStage(value: IndependenceStage): String = value.name

    @TypeConverter
    fun toIndependenceStage(value: String): IndependenceStage =
        IndependenceStage.entries.firstOrNull { it.name == value } ?: IndependenceStage.AWARENESS

    @TypeConverter
    fun fromMonitoringTrackingState(value: MonitoringTrackingState): String = value.name

    @TypeConverter
    fun toMonitoringTrackingState(value: String): MonitoringTrackingState =
        MonitoringTrackingState.entries.firstOrNull { it.name == value } ?: MonitoringTrackingState.UNKNOWN
}

@Database(
    entities = [
        UserPreferencesEntity::class,
        ProtectionScheduleEntity::class,
        SchedulePeriodEntity::class,
        SelectedApplicationEntity::class,
        AppUsageEventEntity::class,
        NotificationEventEntity::class,
        MessageCategoryEntity::class,
        PersonalMessageEntity::class,
        PersonalCommitmentEntity::class,
        DailyReportEntity::class,
        DailyReportAuditEntity::class,
        StreakRecordEntity::class,
        AchievementEntity::class,
        PointsTransactionEntity::class,
        TriggerJournalEntryEntity::class,
        AlternativeActionEntity::class,
        IndependenceMetricEntity::class,
        BackupMetadataEntity::class,
        MonitoringSessionStateEntity::class
    ],
    version = 2,
    exportSchema = false
)
@TypeConverters(NeverBackTypeConverters::class)
abstract class NeverBackDatabase : RoomDatabase() {
    abstract fun userPreferencesDao(): UserPreferencesDao
    abstract fun scheduleDao(): ScheduleDao
    abstract fun selectedAppDao(): SelectedAppDao
    abstract fun usageAndNotificationDao(): UsageAndNotificationDao
    abstract fun messageLibraryDao(): MessageLibraryDao
    abstract fun commitmentAndReportDao(): CommitmentAndReportDao
    abstract fun streakAndAchievementDao(): StreakAndAchievementDao
    abstract fun selfControlToolsDao(): SelfControlToolsDao
    abstract fun monitoringSessionDao(): MonitoringSessionDao

    companion object {
        private val seedMutex = kotlinx.coroutines.sync.Mutex()

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `notification_events` ADD COLUMN `sessionId` TEXT")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `monitoring_session_state` (
                        `id` INTEGER NOT NULL,
                        `trackingState` TEXT NOT NULL,
                        `activePackageName` TEXT,
                        `activeAppLabel` TEXT,
                        `activeClassName` TEXT,
                        `sessionId` TEXT,
                        `sessionStartMillis` INTEGER NOT NULL,
                        `activeUsageEventId` INTEGER,
                        `lastSuccessfulMonitoringMillis` INTEGER NOT NULL,
                        `lastObservedTransitionMillis` INTEGER NOT NULL,
                        `lastObservedEventTimestampMillis` INTEGER NOT NULL,
                        `lastPolledEndMillis` INTEGER NOT NULL,
                        `protectionActiveWindow` INTEGER NOT NULL,
                        `currentStage` INTEGER NOT NULL,
                        `lastReminderMillis` INTEGER NOT NULL,
                        `lastExitedPackageName` TEXT,
                        `lastExitedAtMillis` INTEGER NOT NULL,
                        `updatedAtMillis` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
            }
        }

        fun build(context: Context): NeverBackDatabase {
            lateinit var database: NeverBackDatabase
            database = Room.databaseBuilder(
                context.applicationContext,
                NeverBackDatabase::class.java,
                "neverback_db"
            )
                .addMigrations(MIGRATION_1_2)
                .addCallback(object : Callback() {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        super.onCreate(db)
                        CoroutineScope(Dispatchers.IO).launch {
                            seedDefaults(database)
                        }
                    }
                })
                .build()
            return database
        }

        suspend fun seedDefaults(db: NeverBackDatabase) {
            seedMutex.lock()
            try {
                seedDefaultsInternal(db)
            } finally {
                seedMutex.unlock()
            }
        }

        private suspend fun seedDefaultsInternal(db: NeverBackDatabase) {
            val prefsDao = db.userPreferencesDao()
            if (prefsDao.getPreferences() == null) {
                prefsDao.upsert(UserPreferencesEntity())
            }

            val scheduleDao = db.scheduleDao()
            if (scheduleDao.getAllPeriods().isEmpty()) {
                val scheduleId = scheduleDao.insertSchedule(
                    ProtectionScheduleEntity(id = 1L, name = "Default Protection", isEnabled = true)
                )
                // Period 1: 19:00–02:00 (overnight crossing midnight) every day
                scheduleDao.insertPeriod(
                    SchedulePeriodEntity(
                        scheduleId = scheduleId,
                        label = "Evening & Late Night",
                        startMinuteOfDay = 19 * 60,
                        endMinuteOfDay = 2 * 60,
                        daysOfWeekMask = 0b1111111,
                        isEnabled = true
                    )
                )
                // Period 2: 12:00–16:00 every day
                scheduleDao.insertPeriod(
                    SchedulePeriodEntity(
                        scheduleId = scheduleId,
                        label = "Midday Focus",
                        startMinuteOfDay = 12 * 60,
                        endMinuteOfDay = 16 * 60,
                        daysOfWeekMask = 0b1111111,
                        isEnabled = true
                    )
                )
            }

            val msgDao = db.messageLibraryDao()
            if (msgDao.getCategories().isEmpty()) {
                val quranId = msgDao.insertCategory(
                    MessageCategoryEntity(
                        name = "Quran Verses",
                        nameAr = "آيات قرآنية",
                        type = MessageCategoryType.QURAN_VERSES,
                        isSystem = true,
                        sortOrder = 1
                    )
                )
                val commitmentCatId = msgDao.insertCategory(
                    MessageCategoryEntity(
                        name = "Personal Commitments",
                        nameAr = "الالتزامات الشخصية",
                        type = MessageCategoryType.PERSONAL_COMMITMENTS,
                        isSystem = true,
                        sortOrder = 2
                    )
                )
                val reminderCatId = msgDao.insertCategory(
                    MessageCategoryEntity(
                        name = "Personal Reminders",
                        nameAr = "تذكيرات شخصية",
                        type = MessageCategoryType.PERSONAL_REMINDERS,
                        isSystem = true,
                        sortOrder = 3
                    )
                )
                val motivationCatId = msgDao.insertCategory(
                    MessageCategoryEntity(
                        name = "Motivation",
                        nameAr = "تحفيز",
                        type = MessageCategoryType.MOTIVATION,
                        isSystem = true,
                        sortOrder = 4
                    )
                )
                val firmCatId = msgDao.insertCategory(
                    MessageCategoryEntity(
                        name = "Firm Reminders",
                        nameAr = "تذكيرات حازمة",
                        type = MessageCategoryType.FIRM_REMINDERS,
                        isSystem = true,
                        sortOrder = 5
                    )
                )

                // Stage 1 — Gentle Awareness
                msgDao.insertMessage(
                    PersonalMessageEntity(
                        categoryId = reminderCatId,
                        stage = 1,
                        title = "Gentle Awareness",
                        content = "Take a moment. Remember the decision you made.",
                        priority = 3,
                        sortOrder = 1
                    )
                )
                msgDao.insertMessage(
                    PersonalMessageEntity(
                        categoryId = reminderCatId,
                        stage = 1,
                        title = "Conscious Breath",
                        content = "Pause for three calm breaths before deciding what comes next.",
                        priority = 2,
                        sortOrder = 2
                    )
                )

                // Stage 2 — Personal Reminder
                msgDao.insertMessage(
                    PersonalMessageEntity(
                        categoryId = motivationCatId,
                        stage = 2,
                        title = "Your Reason",
                        content = "You made this decision for a reason. Give yourself a moment to think.",
                        priority = 3,
                        sortOrder = 1
                    )
                )
                msgDao.insertMessage(
                    PersonalMessageEntity(
                        categoryId = motivationCatId,
                        stage = 2,
                        title = "Clarity Over Impulse",
                        content = "A brief pause protects hours of peace of mind.",
                        priority = 2,
                        sortOrder = 2
                    )
                )

                // Stage 3 — Personal Commitment
                msgDao.insertMessage(
                    PersonalMessageEntity(
                        categoryId = commitmentCatId,
                        stage = 3,
                        title = "Personal Commitment",
                        content = "Remember why you started.",
                        priority = 3,
                        sortOrder = 1
                    )
                )

                // Stage 4 — Verified Quran Verses (Exact Surah, Ayah, and source)
                msgDao.insertMessage(
                    PersonalMessageEntity(
                        categoryId = quranId,
                        stage = 4,
                        title = "Al-Hashr 59:18",
                        content = "يَا أَيُّهَا الَّذِينَ آمَنُوا اتَّقُوا اللَّهَ وَلْتَنظُرْ نَفْسٌ مَّا قَدَّمَتْ لِغَدٍ ۖ وَاتَّقُوا اللَّهَ ۚ إِنَّ اللَّهَ خَبِيرٌ بِمَا تَعْمَلُونَ",
                        translation = "O you who have believed, fear Allah. And let every soul look to what it has put forth for tomorrow - and fear Allah. Indeed, Allah is Acquainted with what you do.",
                        surahName = "Al-Hashr (الحشر)",
                        ayahNumber = 18,
                        verifiedSource = "Qur'an 59:18 — Sahih International / Tanzil",
                        priority = 4,
                        sortOrder = 1
                    )
                )
                msgDao.insertMessage(
                    PersonalMessageEntity(
                        categoryId = quranId,
                        stage = 4,
                        title = "An-Nazi'at 79:40",
                        content = "وَأَمَّا مَنْ خَافَ مَقَامَ رَبِّهِ وَنَهَى النَّفْسَ عَنِ الْهَوَىٰ",
                        translation = "But as for he who feared the position of his Lord and prevented the soul from [unlawful] inclination,",
                        surahName = "An-Nazi'at (النازعات)",
                        ayahNumber = 40,
                        verifiedSource = "Qur'an 79:40 — Sahih International / Tanzil",
                        priority = 4,
                        sortOrder = 2
                    )
                )
                msgDao.insertMessage(
                    PersonalMessageEntity(
                        categoryId = quranId,
                        stage = 4,
                        title = "Aal-E-Imran 3:200",
                        content = "يَا أَيُّهَا الَّذِينَ آمَنُوا اصْبِرُوا وَصَابِرُوا وَرَابِطُوا وَاتَّقُوا اللَّهَ لَعَلَّكُمْ تُفْلِحُونَ",
                        translation = "O you who have believed, persevere and endure and remain stationed and fear Allah that you may be successful.",
                        surahName = "Aal-E-Imran (آل عمران)",
                        ayahNumber = 200,
                        verifiedSource = "Qur'an 3:200 — Sahih International / Tanzil",
                        priority = 3,
                        sortOrder = 3
                    )
                )
                msgDao.insertMessage(
                    PersonalMessageEntity(
                        categoryId = quranId,
                        stage = 4,
                        title = "Al-Ankabut 29:69",
                        content = "وَالَّذِينَ جَاهَدُوا فِينَا لَنَهْدِيَنَّهُمْ سُبُلَنَا ۚ وَإِنَّ اللَّهَ لَمَعَ الْمُحْسِنِينَ",
                        translation = "And those who strive for Us - We will surely guide them to Our ways. And indeed, Allah is with the doers of good.",
                        surahName = "Al-Ankabut (العنكبوت)",
                        ayahNumber = 69,
                        verifiedSource = "Qur'an 29:69 — Sahih International / Tanzil",
                        priority = 3,
                        sortOrder = 4
                    )
                )
                msgDao.insertMessage(
                    PersonalMessageEntity(
                        categoryId = quranId,
                        stage = 4,
                        title = "Al-Baqarah 2:153",
                        content = "يَا أَيُّهَا الَّذِينَ آمَنُوا اسْتَعِينُوا بِالصَّبْرِ وَالصَّلَاةِ ۚ إِنَّ اللَّهَ مَعَ الصَّابِرِينَ",
                        translation = "O you who have believed, seek help through patience and prayer. Indeed, Allah is with the patient.",
                        surahName = "Al-Baqarah (البقرة)",
                        ayahNumber = 153,
                        verifiedSource = "Qur'an 2:153 — Sahih International / Tanzil",
                        priority = 3,
                        sortOrder = 5
                    )
                )

                // Stage 5 — Firm Final Reminder (respectful, direct, non-shaming)
                msgDao.insertMessage(
                    PersonalMessageEntity(
                        categoryId = firmCatId,
                        stage = 5,
                        title = "Conscious Choice",
                        content = "Stop for a moment. Make this decision consciously. You are still in control.",
                        priority = 5,
                        sortOrder = 1
                    )
                )
                msgDao.insertMessage(
                    PersonalMessageEntity(
                        categoryId = firmCatId,
                        stage = 5,
                        title = "Hold Your Ground",
                        content = "Close the screen for sixty seconds and decide with a clear mind.",
                        priority = 4,
                        sortOrder = 2
                    )
                )
            }

            val commitDao = db.commitmentAndReportDao()
            if (commitDao.getCommitment() == null) {
                commitDao.upsertCommitment(PersonalCommitmentEntity())
            }

            val streakDao = db.streakAndAchievementDao()
            if (streakDao.getStreakRecord() == null) {
                streakDao.upsertStreakRecord(StreakRecordEntity())
            }
            if (streakDao.getAchievements().isEmpty()) {
                val milestones = listOf(
                    AchievementEntity(milestoneDays = 3, title = "Three Quiet Days", titleAr = "ثلاثة أيام هادئة", description = "Three confirmed days of conscious commitment.", descriptionAr = "ثلاثة أيام مؤكدة من الالتزام الواعي."),
                    AchievementEntity(milestoneDays = 7, title = "First Full Week", titleAr = "الأسبوع الأول", description = "Seven days of steady self-control.", descriptionAr = "سبعة أيام من ضبط النفس المتزن."),
                    AchievementEntity(milestoneDays = 14, title = "Two-Week Anchor", titleAr = "أسبوعان من الثبات", description = "Fourteen days of deliberate choices.", descriptionAr = "أربعة عشر يوماً من الاختيارات الواعية."),
                    AchievementEntity(milestoneDays = 30, title = "Monthly Steadiness", titleAr = "ثبات شهر كامل", description = "Thirty confirmed days of personal discipline.", descriptionAr = "ثلاثون يوماً مؤكداً من الانضباط الشخصي."),
                    AchievementEntity(milestoneDays = 60, title = "Sixty-Day Horizon", titleAr = "أفق الستين يوماً", description = "Two months of calm consistency.", descriptionAr = "شهران من الاستمرارية الهادئة."),
                    AchievementEntity(milestoneDays = 90, title = "Ninety-Day Foundation", titleAr = "أساس التسعين يوماً", description = "A full season of conscious living.", descriptionAr = "موسم كامل من الحياة الواعية."),
                    AchievementEntity(milestoneDays = 180, title = "Half-Year Integrity", titleAr = "نصف عام من النزاهة", description = "One hundred eighty confirmed days.", descriptionAr = "مئة وثمانون يوماً مؤكداً."),
                    AchievementEntity(milestoneDays = 365, title = "Full-Year Mastery", titleAr = "عام كامل من الاتزان", description = "Three hundred sixty-five confirmed days.", descriptionAr = "ثلاثمئة وخمسة وستون يوماً مؤكداً.")
                )
                milestones.forEach { streakDao.upsertAchievement(it) }
            }

            val toolsDao = db.selfControlToolsDao()
            if (toolsDao.getAllAlternativeActions().isEmpty()) {
                val defaults = listOf(
                    AlternativeActionEntity(title = "Read something meaningful", titleAr = "قراءة صفحة نافعة", category = "Mind", sortOrder = 1),
                    AlternativeActionEntity(title = "Take a short walk", titleAr = "المشي لبضع دقائق", category = "Body", sortOrder = 2),
                    AlternativeActionEntity(title = "Pray or reflect quietly", titleAr = "الصلاة أو التأمل الهادئ", category = "Spirit", sortOrder = 3),
                    AlternativeActionEntity(title = "Review a lesson or note", titleAr = "مراجعة درس أو ملاحظة", category = "Growth", sortOrder = 4),
                    AlternativeActionEntity(title = "Put the phone aside for 5 minutes", titleAr = "وضع الهاتف جانباً ٥ دقائق", category = "Pause", sortOrder = 5),
                    AlternativeActionEntity(title = "Complete one small personal task", titleAr = "إنجاز مهمة صغيرة مؤجلة", category = "Action", sortOrder = 6)
                )
                defaults.forEach { toolsDao.insertAlternativeAction(it) }
            }
            if (toolsDao.getIndependenceMetric() == null) {
                toolsDao.upsertIndependenceMetric(IndependenceMetricEntity())
            }
            val monitoringDao = db.monitoringSessionDao()
            if (monitoringDao.getState() == null) {
                monitoringDao.upsertState(MonitoringSessionStateEntity())
            }
        }
    }
}
