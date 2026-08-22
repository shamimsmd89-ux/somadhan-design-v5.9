package com.example.data.repository

import android.util.Log
import com.example.data.database.AppDatabase
import com.example.data.entity.AdditionalChargeEntity
import com.example.data.entity.AdminAuditLogEntity
import com.example.data.entity.BidEntity
import com.example.data.entity.CategoryEntity
import com.example.data.entity.EscrowEntity
import com.example.data.entity.FaqEntity
import com.example.data.entity.MessageEntity
import com.example.data.entity.NotificationEntity
import com.example.data.entity.PlatformSettingEntity
import com.example.data.entity.ProblemEntity
import com.example.data.entity.RatingEntity
import com.example.data.entity.ReputationEventEntity
import com.example.data.entity.TransactionEntity
import com.example.data.entity.UserEntity
import com.example.data.entity.WithdrawalEntity
import com.example.data.security.PasswordHasher
import com.example.util.DistanceUtil
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.firstOrNull
import java.util.UUID

class SomadhanRepository(private val db: AppDatabase) {

    private val userDao = db.userDao()
    private val categoryDao = db.categoryDao()
    private val problemDao = db.problemDao()
    private val bidDao = db.bidDao()
    private val messageDao = db.messageDao()
    private val ratingDao = db.ratingDao()
    private val notificationDao = db.notificationDao()
    private val withdrawalDao = db.withdrawalDao()
    private val transactionDao = db.transactionDao()
    private val platformSettingDao = db.platformSettingDao()
    private val escrowDao = db.escrowDao()
    private val additionalChargeDao = db.additionalChargeDao()
    private val reputationEventDao = db.reputationEventDao()
    private val adminAuditLogDao = db.adminAuditLogDao()
    private val faqDao = db.faqDao()

    data class CommissionBreakdown(
        val baseCommission: Double,
        val extraCommission: Double,
        val totalCommission: Double,
        val netAmount: Double,
        val extraCommissionApplied: Boolean,
        val wasFreeQuotaJob: Boolean
    )

    private suspend fun calculateCommissionBreakdown(
        problem: ProblemEntity,
        solverId: String,
        baseAmount: Double,
        extraAmount: Double
    ): CommissionBreakdown {
        val normalRate = problem.appliedCommissionRate
            ?: platformSettingDao.getSetting("commission_percent")?.toDoubleOrNull()
            ?: 10.0

        // এই জবটা কি accept করার সময় ফ্রি-কোটা হিসেবে লক হয়েছিল? (appliedCommissionRate == 0.0 মানে ফ্রি ছিল)
        val wasFreeQuotaJob = problem.appliedCommissionRate == 0.0

        val baseCommission = if (wasFreeQuotaJob) 0.0 else baseAmount * (normalRate / 100.0)

        val extraToggleOn = platformSettingDao.getSetting("extra_amount_commission_enabled")?.toBooleanStrictOrNull() ?: true
        val extraRate = platformSettingDao.getSetting("extra_amount_commission_percent")?.toDoubleOrNull() ?: 50.0

        // টগল OFF থাকলে extra amount normal rate-এই কমিশন দেবে (পুরনো আচরণ), ফ্রি-কোটা জব হলে extraও ফ্রি থাকবে না —
        // extra bill সবসময় নরমাল বিজনেস রুল মেনে চলবে, ফ্রি-কোটা শুধু base amount-এর জন্য প্রযোজ্য।
        val extraCommission = if (extraAmount <= 0.0) {
            0.0
        } else if (extraToggleOn) {
            extraAmount * (extraRate / 100.0)
        } else {
            extraAmount * (normalRate / 100.0)
        }

        val totalCommission = baseCommission + extraCommission
        val grossAmount = baseAmount + extraAmount
        val netAmount = grossAmount - totalCommission

        return CommissionBreakdown(
            baseCommission = baseCommission,
            extraCommission = extraCommission,
            totalCommission = totalCommission,
            netAmount = netAmount,
            extraCommissionApplied = extraToggleOn && extraAmount > 0.0,
            wasFreeQuotaJob = wasFreeQuotaJob
        )
    }

    private suspend fun resolveCommissionRateForNewJob(solverId: String): Double {
        val normalRate = platformSettingDao.getSetting("commission_percent")?.toDoubleOrNull() ?: 10.0
        val threshold = platformSettingDao.getSetting("free_quota_reputation_threshold")?.toDoubleOrNull() ?: 80.0
        val quotaLimit = platformSettingDao.getSetting("free_quota_job_count")?.toIntOrNull() ?: 10

        val solver = userDao.getUserById(solverId) ?: return normalRate
        if (solver.reputationScore < threshold) return normalRate

        val currentMonthKey = java.text.SimpleDateFormat("yyyy-MM", java.util.Locale.US)
            .format(java.util.Date())

        // মাস পাল্টে গেলে lazy reset
        val (usedCount, resetUser) = if (solver.freeJobsMonthKey != currentMonthKey) {
            0 to solver.copy(freeJobsUsedThisMonth = 0, freeJobsMonthKey = currentMonthKey)
        } else {
            solver.freeJobsUsedThisMonth to solver
        }

        return if (usedCount < quotaLimit) {
            // ফ্রি স্লট ব্যবহার হচ্ছে — কাউন্টার +১ করে সেভ করো
            val updatedUser = resetUser.copy(
                freeJobsUsedThisMonth = usedCount + 1,
                freeJobsMonthKey = currentMonthKey,
                updatedAt = System.currentTimeMillis()
            )
            userDao.updateUser(updatedUser)
            FirebaseSyncManager.syncUser(updatedUser)
            0.0 // কমিশন-ফ্রি
        } else {
            if (resetUser != solver) {
                userDao.updateUser(resetUser)
                FirebaseSyncManager.syncUser(resetUser)
            }
            normalRate
        }
    }

    fun getRecentAuditLogs() = adminAuditLogDao.getRecentLogs()

    suspend fun adminLogChatView(
        problemId: String,
        problemTitle: String,
        details: String = ""
    ) {
        logAdminAction(
            actionType = "VIEW_CHAT",
            targetId = problemId,
            targetName = problemTitle,
            details = details
        )
    }

    suspend fun logAdminCustomAction(
        actionType: String,
        targetId: String,
        targetName: String,
        details: String = ""
    ) {
        logAdminAction(
            actionType = actionType,
            targetId = targetId,
            targetName = targetName,
            details = details
        )
    }

    private suspend fun logAdminAction(
        actionType: String,
        targetId: String,
        targetName: String,
        details: String = ""
    ) {
        try {
            val log = AdminAuditLogEntity(
                id = "LOG_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(6)}",
                actionType = actionType,
                targetId = targetId,
                targetName = targetName,
                details = details,
                timestamp = System.currentTimeMillis()
            )
            adminAuditLogDao.insertLog(log)
        } catch (_: Exception) {
            // Fail-safe
        }
    }

    init {
        // Attach the Room database so all remote Firestore collections (users, posts, bids,
        // withdrawals, categories, ratings, messages) are automatically synced and cached into Room in real time.
        FirebaseSyncManager.attachDatabase(db)
    }

    // ---------------- AUTH & USERS ----------------

    suspend fun getUserByPhone(phone: String): UserEntity? = userDao.getUserByPhone(phone)

    suspend fun getUserByEmail(email: String): UserEntity? = userDao.getUserByEmail(email)

    suspend fun getUserByPhoneOrEmail(phone: String, email: String): UserEntity? = userDao.getUserByPhoneOrEmail(phone, email)

    suspend fun getUserById(id: String): UserEntity? = userDao.getUserById(id)

    fun getUserByIdFlow(id: String): Flow<UserEntity?> = userDao.getUserByIdFlow(id)

    // Caches a user profile fetched from Firestore into the local Room
    // database — used when logging in on a device that doesn't already
    // have this account locally (see cross-device login in the ViewModel).
    suspend fun cacheUserLocally(user: UserEntity) = userDao.insertUser(user)

    fun getAllUsers(): Flow<List<UserEntity>> = userDao.getAllUsers()

    suspend fun updateUser(user: UserEntity, syncLinkedProfiles: Boolean = true) {
        val updated = user.copy(updatedAt = System.currentTimeMillis())
        userDao.updateUser(updated)
        FirebaseSyncManager.syncUser(updated)

        // Keep linked account (User <-> Solver) basic profile info & photo synchronized
        if (syncLinkedProfiles) {
            val rootId = user.linkedAccountId?.takeIf { it.isNotBlank() } ?: user.id
            val linkedList = userDao.getLinkedAccounts(rootId).filter { it.id != user.id }
            val samePhoneEmailList = userDao.getAllUsersList().filter { 
                it.id != user.id && (it.phone == user.phone || (it.email.isNotBlank() && it.email == user.email)) 
            }
            val allLinkedToSync = (linkedList + samePhoneEmailList).distinctBy { it.id }

            for (linked in allLinkedToSync) {
                val syncedLinked = linked.copy(
                    name = user.name,
                    displayUid = if (user.displayUid.isNotBlank()) user.displayUid else linked.displayUid,
                    phone = user.phone,
                    email = user.email,
                    address = user.address,
                    latitude = user.latitude,
                    longitude = user.longitude,
                    profileImageUri = user.profileImageUri,
                    password = user.password,
                    isVerifiedBadge = user.isVerifiedBadge,
                    linkedAccountId = rootId,
                    updatedAt = System.currentTimeMillis()
                )
                userDao.updateUser(syncedLinked)
                FirebaseSyncManager.syncUser(syncedLinked)
            }
        }
    }

    suspend fun updateUserPassword(userId: String, newPass: String) {
        val user = userDao.getUserById(userId) ?: return
        updateUser(user.copy(password = PasswordHasher.hash(newPass)))
    }

    // One-time, transparent migration for accounts created before password
    // hashing was introduced. Called right after a successful legacy
    // (plaintext) login so the stored password becomes a bcrypt hash going
    // forward, locally and in Firestore. The user never notices this happen.
    suspend fun migrateLegacyPlaintextPassword(user: UserEntity, plainPassword: String) {
        updateUser(user.copy(password = PasswordHasher.hash(plainPassword)))
    }

    suspend fun hasExistingSolverProfile(user: UserEntity): Boolean {
        if (user.role == "SOLVER" && user.hasCompletedSolverSetup && user.solverCategories.isNotBlank()) {
            return true
        }
        val rootAccountId = user.linkedAccountId?.takeIf { it.isNotBlank() } ?: user.id
        val solverAcc = userDao.getLinkedUserByRole(rootAccountId, "SOLVER")
            ?: userDao.getUserByContactAndRole(user.phone, user.email, "SOLVER")
        return solverAcc != null && (solverAcc.hasCompletedSolverSetup || solverAcc.solverCategories.isNotBlank())
    }

    suspend fun registerUser(
        name: String,
        phone: String,
        email: String,
        password: String,
        role: String,
        latitude: Double,
        longitude: Double,
        address: String,
        solverCategories: List<String>
    ): Result<UserEntity> {
        val existing = userDao.getUserByPhoneOrEmail(phone.trim(), email.trim())
        if (existing != null) {
            return Result.failure(Exception("এই মোবাইল নম্বর বা ইমেইল দিয়ে ইতোমধ্যে অ্যাকাউন্ট রয়েছে। অনুগ্রহ করে লগইন করুন।"))
        }
        // Also check the cloud in case this phone/email was registered on a
        // different device — without this, a second device could create a
        // duplicate account with the same phone number.
        val existingInCloud = FirebaseSyncManager.fetchUserByCredentialFromCloud(phone.trim(), email.trim())
        if (existingInCloud != null) {
            cacheUserLocally(existingInCloud)
            return Result.failure(Exception("এই মোবাইল নম্বর বা ইমেইল দিয়ে ইতোমধ্যে অ্যাকাউন্ট রয়েছে। অনুগ্রহ করে লগইন করুন।"))
        }

        val newUser = UserEntity(
            id = "USER_${UUID.randomUUID().toString().take(8)}",
            displayUid = (100000000L + (Math.random() * 899999999L).toLong()).toString(),
            name = name.trim(),
            phone = phone.trim(),
            email = email.trim(),
            password = PasswordHasher.hash(password),
            role = role,
            latitude = latitude,
            longitude = longitude,
            address = address.trim(),
            isKycVerified = false,
            kycStatus = "none",
            hasCompletedSolverSetup = role == "SOLVER",
            solverCategories = solverCategories.joinToString(","),
            hasUserRole = true,
            hasSolverRole = role == "SOLVER",
            balance = 0.0,
            updatedAt = System.currentTimeMillis()
        )
        userDao.insertUser(newUser)
        FirebaseSyncManager.syncUser(newUser)

        // Add welcome notification
        val welcomeNotif = NotificationEntity(
            id = "NOTIF_${UUID.randomUUID().toString().take(8)}",
            userId = newUser.id,
            title = "সমাধান প্ল্যাটফর্মে স্বাগতম!",
            message = if (role == "SOLVER") "আপনার অ্যাকাউন্ট তৈরি হয়েছে। কাজ শুরু করতে প্রোফাইল থেকে KYC সম্পন্ন করুন।"
                      else "আপনার অ্যাকাউন্ট সফলভাবে তৈরি হয়েছে। যেকোনো সমস্যা পোস্ট করুন মুহূর্তেই!",
            targetType = if (role == "SOLVER") "kyc" else "role",
            targetId = newUser.id
        )
        notificationDao.insertNotification(welcomeNotif)

        return Result.success(newUser)
    }

    suspend fun switchRole(user: UserEntity, newRole: String, newCategories: List<String> = emptyList()): UserEntity {
        val rootAccountId = user.linkedAccountId?.takeIf { it.isNotBlank() } ?: user.id

        // Ensure original record retains the common linkedAccountId and synced info
        val updatedOriginal = user.copy(
            linkedAccountId = rootAccountId,
            hasUserRole = true,
            hasSolverRole = if (newRole == "SOLVER" || user.role == "SOLVER") true else user.hasSolverRole,
            updatedAt = System.currentTimeMillis()
        )
        userDao.updateUser(updatedOriginal)
        FirebaseSyncManager.syncUser(updatedOriginal)

        // Check if an existing linked account for this person already exists in the target role
        val existingLinked = userDao.getLinkedUserByRole(rootAccountId, newRole)
            ?: userDao.getUserByContactAndRole(user.phone, user.email, newRole)

        val resultUser: UserEntity = if (existingLinked != null) {
            val finalCategories = if (newRole == "SOLVER") {
                if (newCategories.isNotEmpty()) newCategories.joinToString(",")
                else if (existingLinked.solverCategories.isNotBlank()) existingLinked.solverCategories
                else user.solverCategories
            } else existingLinked.solverCategories

            val updatedLinked = existingLinked.copy(
                name = user.name,
                phone = user.phone,
                email = user.email,
                password = user.password,
                address = user.address,
                latitude = user.latitude,
                longitude = user.longitude,
                profileImageUri = user.profileImageUri,
                isVerifiedBadge = user.isVerifiedBadge,
                linkedAccountId = rootAccountId,
                hasUserRole = true,
                hasSolverRole = true,
                hasCompletedSolverSetup = if (newRole == "SOLVER") true else existingLinked.hasCompletedSolverSetup,
                solverCategories = finalCategories,
                updatedAt = System.currentTimeMillis()
            )
            userDao.updateUser(updatedLinked)
            FirebaseSyncManager.syncUser(updatedLinked)
            updatedLinked
        } else {
            // Create a brand new distinct UserEntity record linked via linkedAccountId
            val newId = if (newRole == "SOLVER") "SOLVER_${UUID.randomUUID().toString().take(8)}" else "USER_${UUID.randomUUID().toString().take(8)}"
            val categoriesToUse = if (newRole == "SOLVER") {
                if (newCategories.isNotEmpty()) newCategories.joinToString(",") else user.solverCategories
            } else ""

            val newEntry = UserEntity(
                id = newId,
                displayUid = if (user.displayUid.isNotBlank()) user.displayUid else (100000000L + (Math.random() * 899999999L).toLong()).toString(),
                name = user.name,
                phone = user.phone,
                email = user.email,
                password = user.password,
                role = newRole,
                latitude = user.latitude,
                longitude = user.longitude,
                address = user.address,
                profileImageUri = user.profileImageUri,
                isKycVerified = if (newRole == "SOLVER") user.isKycVerified else false,
                kycStatus = if (newRole == "SOLVER") user.kycStatus else "none",
                kycDocumentType = user.kycDocumentType,
                kycDocumentNumber = user.kycDocumentNumber,
                kycDocumentImage = user.kycDocumentImage,
                kycDocumentFrontImage = user.kycDocumentFrontImage,
                kycDocumentBackImage = user.kycDocumentBackImage,
                kycSelfieImage = user.kycSelfieImage,
                kycFirstName = user.kycFirstName,
                kycLastName = user.kycLastName,
                kycAddress = user.kycAddress,
                kycSubmissionDate = user.kycSubmissionDate,
                kycRejectReason = user.kycRejectReason,
                hasCompletedSolverSetup = if (newRole == "SOLVER") (categoriesToUse.isNotBlank()) else true,
                solverCategories = categoriesToUse,
                balance = 0.0,
                isVerifiedBadge = user.isVerifiedBadge,
                isBanned = false,
                isRestricted = false,
                hasUserRole = true,
                hasSolverRole = true,
                linkedAccountId = rootAccountId,
                createdAt = System.currentTimeMillis(),
                updatedAt = System.currentTimeMillis()
            )
            userDao.insertUser(newEntry)
            FirebaseSyncManager.syncUser(newEntry)
            newEntry
        }

        // Send role change notification to the switched profile
        val roleNotif = NotificationEntity(
            id = "NOTIF_${UUID.randomUUID().toString().take(8)}",
            userId = resultUser.id,
            title = "অ্যাকাউন্ট রোল পরিবর্তন",
            message = "আপনার অ্যাকাউন্ট সফলভাবে ${if (newRole == "SOLVER") "সমাধানকারী (Solver)" else "ইউজার (User)"} মোডে পরিবর্তিত হয়েছে।",
            targetType = "profile",
            targetId = resultUser.id
        )
        notificationDao.insertNotification(roleNotif)

        return resultUser
    }

    // ---------------- CATEGORIES ----------------

    fun getAllCategories(): Flow<List<CategoryEntity>> = categoryDao.getAllCategories()

    suspend fun insertCategory(category: CategoryEntity) {
        categoryDao.insertCategory(category)
        FirebaseSyncManager.syncCategory(category)
        logAdminAction(
            actionType = "ADD_CATEGORY",
            targetId = category.id,
            targetName = category.nameBangla,
            details = "নতুন ক্যাটাগরি যুক্ত করা হয়েছে (${category.nameEnglish})"
        )
    }

    suspend fun adminUpdateCategory(category: CategoryEntity) {
        categoryDao.updateCategory(category)
        FirebaseSyncManager.syncCategory(category)
        logAdminAction(
            actionType = "UPDATE_CATEGORY",
            targetId = category.id,
            targetName = category.nameBangla,
            details = "বাজেট: ৳${category.minBudget.toInt()} - ৳${category.maxBudget.toInt()}"
        )
    }

    suspend fun adminToggleCategoryActive(categoryId: String, isActive: Boolean) {
        categoryDao.setCategoryActive(categoryId, isActive)
        val updatedCategory = categoryDao.getAllCategories().firstOrNull()?.find { it.id == categoryId }
        if (updatedCategory != null) {
            FirebaseSyncManager.syncCategory(updatedCategory)
        }
        logAdminAction(
            actionType = if (isActive) "ENABLE_CATEGORY" else "DISABLE_CATEGORY",
            targetId = categoryId,
            targetName = categoryId,
            details = if (isActive) "ক্যাটাগরি সক্রিয় করা হয়েছে" else "ক্যাটাগরি নিষ্ক্রিয় করা হয়েছে"
        )
    }

    suspend fun deleteCategory(categoryId: String) {
        categoryDao.deleteCategory(categoryId)
        FirebaseSyncManager.deleteFromCloud("categories", categoryId)
        logAdminAction(
            actionType = "DELETE_CATEGORY",
            targetId = categoryId,
            targetName = categoryId,
            details = "ক্যাটাগরি এবং সলভারের সংশ্লিষ্ট স্কিল মুছে ফেলা হয়েছে"
        )

        // Cascade removal from Solvers' selected categories and send notification
        val users = userDao.getAllUsers().firstOrNull() ?: emptyList()
        users.forEach { user ->
            if (user.solverCategories.isNotBlank()) {
                val catList = user.solverCategories.split(",").map { it.trim() }.filter { it.isNotBlank() }
                if (catList.contains(categoryId)) {
                    val updatedCats = catList.filter { it != categoryId }.joinToString(",")
                    userDao.updateUser(user.copy(solverCategories = updatedCats, updatedAt = System.currentTimeMillis()))

                    val notif = NotificationEntity(
                        id = "NOTIF_${UUID.randomUUID().toString().take(8)}",
                        userId = user.id,
                        title = "স্কিল ক্যাটাগরি আপডেট",
                        message = "আপনার নির্বাচিত একটি স্কিল ক্যাটাগরি প্ল্যাটফর্ম অ্যাডমিন কর্তৃক অপসারিত হয়েছে।",
                        targetType = "solver_skills",
                        targetId = user.id
                    )
                    notificationDao.insertNotification(notif)
                }
            }
        }
    }

    suspend fun canFavoriteSolver(userId: String, solverId: String): Boolean {
        if (userId.isBlank() || solverId.isBlank() || userId == solverId) return false
        val completedVirtualJobs = problemDao.getCompletedProblemsBetween(userId, solverId)
        return completedVirtualJobs.any { !it.isPhysical }
    }

    suspend fun getCompletedProblemsBetween(userId: String, solverId: String): List<ProblemEntity> {
        return problemDao.getCompletedProblemsBetween(userId, solverId)
    }

    suspend fun toggleFavoriteSolver(userId: String, solverId: String): Boolean {
        val user = userDao.getUserById(userId) ?: return false
        val currentList = user.favoriteSolverIds.split(",").map { it.trim() }.filter { it.isNotBlank() }.toMutableList()
        val isNowFavorite: Boolean
        if (currentList.contains(solverId)) {
            currentList.remove(solverId)
            isNowFavorite = false
        } else {
            currentList.add(solverId)
            isNowFavorite = true
        }
        val updatedString = currentList.joinToString(",")
        val updatedUser = user.copy(favoriteSolverIds = updatedString, updatedAt = System.currentTimeMillis())
        userDao.updateFavoriteSolverIds(userId, updatedString, updatedUser.updatedAt)
        FirebaseSyncManager.syncUser(updatedUser)
        return isNowFavorite
    }

    suspend fun addFavoriteSolver(userId: String, solverId: String): Boolean {
        val user = userDao.getUserById(userId) ?: return false
        val currentList = user.favoriteSolverIds.split(",").map { it.trim() }.filter { it.isNotBlank() }.toMutableList()
        if (currentList.contains(solverId)) {
            return false // Already added
        }
        currentList.add(solverId)
        val updatedString = currentList.joinToString(",")
        val updatedUser = user.copy(favoriteSolverIds = updatedString, updatedAt = System.currentTimeMillis())
        userDao.updateFavoriteSolverIds(userId, updatedString, updatedUser.updatedAt)
        FirebaseSyncManager.syncUser(updatedUser)
        return true
    }

    suspend fun getFavoriteSolvers(userId: String): List<UserEntity> {
        val user = userDao.getUserById(userId) ?: return emptyList()
        val ids = user.favoriteSolverIds.split(",").map { it.trim() }.filter { it.isNotBlank() }
        return ids.mapNotNull { userDao.getUserById(it) }
    }

    suspend fun ensureCategoriesSeeded() {
        val existing = categoryDao.getAllCategories().firstOrNull() ?: emptyList()
        if (existing.isEmpty()) {
            val defaultCategories = listOf(
                CategoryEntity(
                    id = "CAT_ELEC",
                    nameBangla = "ইলেকট্রিশিয়ান ও ওয়্যারিং",
                    nameEnglish = "Electrician & Wiring",
                    isPhysical = true,
                    iconName = "Bolt",
                    keywords = "কারেন্ট,ফ্যান,সুইচ,ওয়্যারিং,শর্ট সার্কিট,বাল্ব,বিদ্যুৎ,wiring,switch,fan,circuit,ac,light,fuse,meter,voltage",
                    minBudget = 200.0,
                    maxBudget = 2000.0
                ),
                CategoryEntity(
                    id = "CAT_PLUMB",
                    nameBangla = "প্লাম্বিং ও পাইপফিটিং",
                    nameEnglish = "Plumbing & Pipefitting",
                    isPhysical = true,
                    iconName = "Plumbing",
                    keywords = "পানি,ট্যাপ,পাইপ,বেসিন,প্লাম্বার,লিক,লাইল,pipe,leak,tap,basin,commode,faucet,drainage,water",
                    minBudget = 250.0,
                    maxBudget = 2500.0
                ),
                CategoryEntity(
                    id = "CAT_TECH",
                    nameBangla = "কম্পিউটার ও আইটি সাপোর্ট",
                    nameEnglish = "Computer & IT Support",
                    isPhysical = false,
                    iconName = "Computer",
                    keywords = "উইন্ডোজ,ল্যাপটপ,কম্পিউটার,পিসি,সফটওয়্যার,ইন্সটল,প্রিন্টার,windows,laptop,computer,pc,software,install,slow,ram,ssd,display,printer",
                    minBudget = 300.0,
                    maxBudget = 3000.0
                ),
                CategoryEntity(
                    id = "CAT_AC",
                    nameBangla = "এসি ও রেফ্রিজারেটর সার্ভিসিং",
                    nameEnglish = "AC & Refrigerator Servicing",
                    isPhysical = true,
                    iconName = "AcUnit",
                    keywords = "এসি,ফ্রিজ,গ্যাস,ঠান্ডা,কুলিং,সার্ভিসিং,ac,fridge,cooling,gas,repair,inverter",
                    minBudget = 500.0,
                    maxBudget = 5000.0
                ),
                CategoryEntity(
                    id = "CAT_HOME",
                    nameBangla = "গৃহস্থালি মেরামত ও শিফটিং",
                    nameEnglish = "Home Repair & Shifting",
                    isPhysical = true,
                    iconName = "HomeRepairService",
                    keywords = "শিফটিং,রং,ফার্নিচার,কাঠমিস্ত্রি,মেরামত,carpenter,paint,furniture,drill,shifting,door,lock",
                    minBudget = 400.0,
                    maxBudget = 4000.0
                ),
                CategoryEntity(
                    id = "CAT_GRAPHIC",
                    nameBangla = "গ্রাফিক ডিজাইন ও ফটো এডিট",
                    nameEnglish = "Graphic Design & Photo Edit",
                    isPhysical = false,
                    iconName = "DesignServices",
                    keywords = "লোগো,ব্যানার,পোস্টার,ছবি,এডিটিং,ডিজাইন,logo,banner,poster,photo,photoshop,illustrator,canva,thumbnail",
                    minBudget = 200.0,
                    maxBudget = 2500.0
                ),
                CategoryEntity(
                    id = "CAT_WEB",
                    nameBangla = "ওয়েব ডেভেলপমেন্ট ও কোডিং",
                    nameEnglish = "Web Development & Coding",
                    isPhysical = false,
                    iconName = "Code",
                    keywords = "ওয়েবসাইট,কোডিং,প্রোগ্রামিং,ওয়েব,এইচটিএমএল,website,web,html,css,javascript,react,wordpress,backend,database,app",
                    minBudget = 500.0,
                    maxBudget = 10000.0
                ),
                CategoryEntity(
                    id = "CAT_TUTOR",
                    nameBangla = "হোম ও অনলাইন টিউশন",
                    nameEnglish = "Home & Online Tuition",
                    isPhysical = true,
                    iconName = "School",
                    keywords = "টিউশন,পড়ানো,টিচার,ইংরেজি,গণিত,টিউটর,tuition,teacher,math,english,science,physics,study",
                    minBudget = 500.0,
                    maxBudget = 6000.0
                )
            )
            categoryDao.insertCategories(defaultCategories)
        }
    }

    // ---------------- FAQ (Frequently Asked Questions) ----------------

    fun getActiveFaqs(): Flow<List<FaqEntity>> = faqDao.getActiveFaqs()

    fun getActiveFaqsForAudience(audience: String): Flow<List<FaqEntity>> = faqDao.getActiveFaqsForAudience(audience)

    fun getAllFaqsForAdmin(): Flow<List<FaqEntity>> = faqDao.getAllFaqs()

    fun getAllFaqsForAudience(audience: String): Flow<List<FaqEntity>> = faqDao.getAllFaqsForAudience(audience)

    suspend fun getFaqById(id: String): FaqEntity? = faqDao.getFaqById(id)

    suspend fun addFaq(
        question: String,
        answer: String,
        targetAudience: String = "USER",
        displayOrder: Int = 0,
        isActive: Boolean = true
    ): FaqEntity {
        val faq = FaqEntity(
            id = "FAQ_${UUID.randomUUID().toString().take(8)}",
            question = question.trim(),
            answer = answer.trim(),
            targetAudience = targetAudience,
            displayOrder = displayOrder,
            isActive = isActive,
            createdAt = System.currentTimeMillis()
        )
        faqDao.insertFaq(faq)
        FirebaseSyncManager.syncFaq(faq)
        logAdminAction("ADD_FAQ", faq.id, faq.question, "FAQ ($targetAudience) তৈরি করা হয়েছে")
        return faq
    }

    suspend fun updateFaq(faq: FaqEntity) {
        faqDao.updateFaq(faq)
        FirebaseSyncManager.syncFaq(faq)
        logAdminAction("UPDATE_FAQ", faq.id, faq.question, "FAQ আপডেট করা হয়েছে")
    }

    suspend fun deleteFaq(faq: FaqEntity) {
        faqDao.deleteFaq(faq)
        FirebaseSyncManager.deleteFromCloud("faqs", faq.id)
        logAdminAction("DELETE_FAQ", faq.id, faq.question, "FAQ মুছে ফেলা হয়েছে")
    }

    suspend fun deleteFaqById(id: String) {
        faqDao.deleteFaqById(id)
        FirebaseSyncManager.deleteFromCloud("faqs", id)
        logAdminAction("DELETE_FAQ", id, id, "FAQ আইডি দিয়ে মুছে ফেলা হয়েছে")
    }

    suspend fun ensureFaqsSeeded() {
        val existing = faqDao.getAllFaqs().firstOrNull() ?: emptyList()
        if (existing.isEmpty()) {
            val defaultFaqs = listOf(
                // User FAQs
                FaqEntity(
                    id = "FAQ_USER_01",
                    question = "কীভাবে সমস্যা পোস্ট করব?",
                    answer = "হোম স্ক্রিনের নিচে 'সমস্যা পোস্ট' বাটনে চাপ দিন। আপনার সমস্যার ক্যাটাগরি, বিস্তারিত বিবরণ, এলাকা/লোকেশন ও আনুমানিক বাজেট দিয়ে পোস্ট নিশ্চিত করুন।",
                    targetAudience = "USER",
                    displayOrder = 1,
                    isActive = true
                ),
                FaqEntity(
                    id = "FAQ_USER_02",
                    question = "টাকা কখন সলভারকে দেওয়া হয়?",
                    answer = "বিড গ্রহণের পর পেমেন্ট এসক্রোতে নিরাপদে জমা থাকে। কাজ সম্পূর্ণ সন্তোষজনকভাবে শেষ হওয়ার পর আপনার নিশ্চিতকরণ সাপেক্ষে সলভারের একাউন্টে টাকা পৌঁছায়।",
                    targetAudience = "USER",
                    displayOrder = 2,
                    isActive = true
                ),
                FaqEntity(
                    id = "FAQ_USER_03",
                    question = "বিড কীভাবে অ্যাকসেপ্ট করব?",
                    answer = "আপনার পোস্টের বিস্তারিত স্ক্রিনে গিয়ে সলভারদের দেওয়া অফার ও রেটিং দেখুন। পছন্দের বিডের পাশে 'অ্যাকসেপ্ট করুন' বোতামে চাপুন।",
                    targetAudience = "USER",
                    displayOrder = 3,
                    isActive = true
                ),
                FaqEntity(
                    id = "FAQ_USER_04",
                    question = "রিফান্ড কীভাবে পাব?",
                    answer = "সলভার কাজ না করলে বা কোনো অনাকাঙ্ক্ষিত জটিলতা তৈরি হলে সাপোর্ট সেন্টারে যোগাযোগ করে অথবা বিরোধ (Dispute) নিষ্পত্তির মাধ্যমে সরাসরি ওয়ালেটে রিফান্ড পেতে পারেন।",
                    targetAudience = "USER",
                    displayOrder = 4,
                    isActive = true
                ),
                // Solver FAQs
                FaqEntity(
                    id = "FAQ_SOLVER_01",
                    question = "সলভার হিসেবে কীভাবে কাজে বিড করব?",
                    answer = "হোম ফিডে উন্মুক্ত সমস্যাগুলো দেখুন। আপনার দক্ষতা অনুযায়ী কাজের বিস্তারিত পেজে গিয়ে প্রস্তাবিত মূল্য ও আনুমানিক সময় দিয়ে বিড সাবমিট করুন।",
                    targetAudience = "SOLVER",
                    displayOrder = 1,
                    isActive = true
                ),
                FaqEntity(
                    id = "FAQ_SOLVER_02",
                    question = "কাজের পেমেন্ট কীভাবে উইথড্র করব?",
                    answer = "কাজ সম্পন্ন হলে এবং গ্রাহক অনুমোদন দিলে কমিশন বাদে নিট অর্থ আপনার ওয়ালেটে জমা হবে। ওয়ালেট পেজ থেকে বিকাশ, নগদ বা রকেটের মাধ্যমে টাকা তোলার রিকোয়েস্ট পাঠাতে পারবেন।",
                    targetAudience = "SOLVER",
                    displayOrder = 2,
                    isActive = true
                ),
                FaqEntity(
                    id = "FAQ_SOLVER_03",
                    question = "বিড করার পর কি বাতিল করা যায়?",
                    answer = "গ্রাহক বিড গ্রহণ করার পূর্ব পর্যন্ত বিড প্রত্যাহার করা যাবে না। তবে গ্রাহক বিড গ্রহণ করে কাজ শুরু করার পর কোনো অনিবার্য কারণে সমস্যা হলে শর্তসাপেক্ষে কাজ বাতিলের ব্যবস্থা রয়েছে।",
                    targetAudience = "SOLVER",
                    displayOrder = 3,
                    isActive = true
                ),
                FaqEntity(
                    id = "FAQ_SOLVER_04",
                    question = "কমিশন কীভাবে কাটা হয়?",
                    answer = "প্ল্যাটফর্মের নির্ধারিত ফি কাজের মোট বাজেট থেকে স্বয়ংক্রিয়ভাবে কর্তন করে অবশিষ্ট সম্পূর্ণ টাকা সলভারের ওয়ালেটে জমা হয়।",
                    targetAudience = "SOLVER",
                    displayOrder = 4,
                    isActive = true
                )
            )
            faqDao.insertFaqs(defaultFaqs)
        }
    }

    // ---------------- PROBLEMS ----------------

    fun getAllProblems(): Flow<List<ProblemEntity>> = problemDao.getAllProblems()

    fun getOpenProblems(): Flow<List<ProblemEntity>> = problemDao.getOpenProblems()

    fun getCompletedProblems(): Flow<List<ProblemEntity>> = problemDao.getCompletedProblems()

    fun getActiveProblemsByUserId(userId: String): Flow<List<ProblemEntity>> = problemDao.getActiveProblemsByUserId(userId)

    fun getCompletedProblemsByUserId(userId: String): Flow<List<ProblemEntity>> = problemDao.getCompletedProblemsByUserId(userId)

    fun getProblemsByUserId(userId: String): Flow<List<ProblemEntity>> = problemDao.getProblemsByUserId(userId)

    fun getCompletedProblemsBySolver(solverId: String): Flow<List<ProblemEntity>> = problemDao.getCompletedProblemsBySolver(solverId)

    suspend fun getProblemById(id: String): ProblemEntity? = problemDao.getProblemById(id)

    fun getProblemByIdFlow(id: String): Flow<ProblemEntity?> = problemDao.getProblemByIdFlow(id)

    suspend fun createProblem(
        user: UserEntity,
        title: String,
        description: String,
        category: CategoryEntity,
        latitude: Double,
        longitude: Double,
        address: String,
        minBudget: Double,
        maxBudget: Double,
        urgency: String
    ): ProblemEntity {
        val currentCommRate = platformSettingDao.getSetting("commission_percent")?.toDoubleOrNull() ?: 10.0
        val problem = ProblemEntity(
            id = "PROB_${UUID.randomUUID().toString().take(8)}",
            userId = user.id,
            userName = user.name,
            userPhone = user.phone,
            categoryId = category.id,
            categoryName = category.nameBangla,
            isPhysical = category.isPhysical,
            title = title.trim(),
            description = description.trim(),
            latitude = latitude,
            longitude = longitude,
            userAddress = address.trim(),
            minBudget = minBudget,
            maxBudget = maxBudget,
            urgency = urgency,
            status = "OPEN",
            appliedCommissionRate = null,
            createdAt = System.currentTimeMillis(),
            lastActivityAt = System.currentTimeMillis()
        )
        problemDao.insertProblem(problem)
        FirebaseSyncManager.syncProblem(problem)

        // Notification to user
        notificationDao.insertNotification(
            NotificationEntity(
                id = "NOTIF_${UUID.randomUUID().toString().take(8)}",
                userId = user.id,
                title = "সমস্যা পোস্ট নিশ্চিত হয়েছে",
                message = "\"$title\" সমস্যাটি সফলভাবে পোস্ট হয়েছে। শীঘ্রই সমাধানকারীরা বিড করবেন।",
                targetType = "problem",
                targetId = problem.id,
                relatedProblemId = problem.id
            )
        )

        applyCappedActivityReputation(user.id, "PROBLEM_POSTED", 0.2, problem.id, "নতুন সমস্যা পোস্ট করেছেন")

        return problem
    }

    suspend fun createDirectContract(
        user: UserEntity,
        solver: UserEntity,
        title: String,
        description: String,
        category: CategoryEntity,
        budget: Double,
        durationDays: Int,
        address: String,
        latitude: Double,
        longitude: Double
    ): ProblemEntity {
        val problemId = "PROB_DIR_${UUID.randomUUID().toString().take(8)}"
        val problem = ProblemEntity(
            id = problemId,
            userId = user.id,
            userName = user.name,
            userPhone = user.phone,
            categoryId = category.id,
            categoryName = category.nameBangla,
            isPhysical = category.isPhysical,
            title = title.trim(),
            description = description.trim(),
            latitude = latitude,
            longitude = longitude,
            userAddress = address.trim(),
            minBudget = budget,
            maxBudget = budget,
            urgency = "সাধারণ",
            status = "OPEN",
            bidsCount = 1,
            acceptedSolverId = solver.id,
            acceptedSolverName = solver.name,
            acceptedAmount = budget,
            createdAt = System.currentTimeMillis(),
            lastActivityAt = System.currentTimeMillis(),
            isDirectContract = true,
            isPublic = false,
            directContractStatus = "PENDING_ACCEPTANCE",
            deadline = "$durationDays দিন"
        )
        problemDao.insertProblem(problem)
        FirebaseSyncManager.syncProblem(problem)

        sendMessage(
            problemId = problemId,
            senderId = user.id,
            receiverId = solver.id,
            senderName = user.name,
            content = "সরাসরি প্রজেক্ট প্রস্তাব: $title (বাজেট: ৳${DistanceUtil.toBengaliDigits(budget.toInt().toString())}, মেয়াদ: $durationDays দিন)",
            isDirectContractProposal = true,
            directContractBudget = budget,
            directContractDuration = "$durationDays দিন"
        )

        val notif = NotificationEntity(
            id = "NOTIF_${UUID.randomUUID().toString().take(8)}",
            userId = solver.id,
            title = "নতুন সরাসরি কাজের প্রস্তাব! 🎯",
            message = "${user.name} আপনাকে সরাসরি \"$title\" কাজটি অফার করেছেন (বাজেট: ৳${DistanceUtil.toBengaliDigits(budget.toInt().toString())})। চ্যাটে বিস্তারিত দেখুন।",
            targetType = "problem",
            targetId = problemId,
            relatedProblemId = problemId
        )
        notificationDao.insertNotification(notif)
        FirebaseSyncManager.syncNotification(notif)

        return problem
    }

    suspend fun acceptDirectContractProposal(problemId: String, solverId: String): ProblemEntity? {
        val problem = problemDao.getProblemById(problemId) ?: return null
        if (!problem.isDirectContract || problem.acceptedSolverId != solverId) return null
        if (problem.directContractStatus != "PENDING_ACCEPTANCE") return problem

        val currentRate = problem.appliedCommissionRate ?: resolveCommissionRateForNewJob(solverId)

        val updatedProblem = problem.copy(
            directContractStatus = "ACCEPTED",
            status = "IN_PROGRESS",
            appliedCommissionRate = currentRate,
            lastActivityAt = System.currentTimeMillis()
        )
        problemDao.updateProblem(updatedProblem)
        FirebaseSyncManager.syncProblem(updatedProblem)

        // Open Escrow
        val contractBudget = problem.acceptedAmount ?: problem.minBudget
        val escrow = EscrowEntity(
            id = "ESCROW_${UUID.randomUUID().toString().take(8)}",
            problemId = problem.id,
            problemTitle = problem.title,
            userId = problem.userId,
            solverId = solverId,
            baseAmount = contractBudget
        )
        escrowDao.insert(escrow)
        FirebaseSyncManager.syncEscrow(escrow)

        // Notification to User
        val userNotif = NotificationEntity(
            id = "NOTIF_${UUID.randomUUID().toString().take(8)}",
            userId = problem.userId,
            title = "সরাসরি কাজের প্রস্তাব গৃহীত হয়েছে! 🎉",
            message = "${problem.acceptedSolverName ?: "সমাধানকারী"} আপনার সরাসরি কাজের প্রস্তাব (\"${problem.title}\") গ্রহণ করেছেন। Escrow-তে বাজেট ৳${DistanceUtil.toBengaliDigits(contractBudget.toInt().toString())} সুরক্ষিত আছে এবং কাজ শুরু হয়েছে।",
            targetType = "problem",
            targetId = problem.id,
            relatedProblemId = problem.id
        )
        notificationDao.insertNotification(userNotif)
        FirebaseSyncManager.syncNotification(userNotif)

        // Send status confirmation in chat
        sendMessage(
            problemId = problemId,
            senderId = solverId,
            receiverId = problem.userId,
            senderName = problem.acceptedSolverName ?: "সমাধানকারী",
            content = "✅ আমি সরাসরি কাজের চুক্তি গ্রহণ করেছি। কাজ শুরু করা হলো।"
        )

        applyCappedActivityReputation(solverId, "BID_WON", 0.5, problem.id, "সরাসরি প্রজেক্ট চুক্তি গ্রহণ করেছেন")
        return updatedProblem
    }

    suspend fun declineDirectContractProposal(problemId: String, solverId: String, reason: String = ""): ProblemEntity? {
        val problem = problemDao.getProblemById(problemId) ?: return null
        if (!problem.isDirectContract || problem.acceptedSolverId != solverId) return null
        if (problem.directContractStatus != "PENDING_ACCEPTANCE") return problem

        val updatedProblem = problem.copy(
            directContractStatus = "DECLINED",
            status = "CANCELLED",
            lastActivityAt = System.currentTimeMillis()
        )
        problemDao.updateProblem(updatedProblem)
        FirebaseSyncManager.syncProblem(updatedProblem)

        val reasonText = if (reason.isNotBlank()) " (কারণ: $reason)" else ""

        // Notification to User
        val userNotif = NotificationEntity(
            id = "NOTIF_${UUID.randomUUID().toString().take(8)}",
            userId = problem.userId,
            title = "সরাসরি কাজের প্রস্তাব প্রত্যাখ্যাত ❌",
            message = "${problem.acceptedSolverName ?: "সমাধানকারী"} আপনার সরাসরি কাজের প্রস্তাব (\"${problem.title}\") প্রত্যাখ্যান করেছেন$reasonText।",
            targetType = "problem",
            targetId = problem.id,
            relatedProblemId = problem.id
        )
        notificationDao.insertNotification(userNotif)
        FirebaseSyncManager.syncNotification(userNotif)

        // Send decline notice in chat
        sendMessage(
            problemId = problemId,
            senderId = solverId,
            receiverId = problem.userId,
            senderName = problem.acceptedSolverName ?: "সমাধানকারী",
            content = "❌ আমি আন্তরিকভাবে দুঃখিত, এই সরাসরি কাজের প্রস্তাবটি গ্রহণ করা সম্ভব হচ্ছে না$reasonText।"
        )

        return updatedProblem
    }

    suspend fun reportUser(reporterId: String, reportedUserId: String, reason: String, problemId: String? = null) {
        val reporter = userDao.getUserById(reporterId)
        val reported = userDao.getUserById(reportedUserId)
        logAdminAction(
            actionType = "REPORT_USER",
            targetId = reportedUserId,
            targetName = reported?.name ?: reportedUserId,
            details = "রিপোর্টকারী: ${reporter?.name ?: reporterId}, কারণ: $reason${if (problemId != null) ", রেফারেন্স: $problemId" else ""}"
        )
    }

    suspend fun deleteProblem(problemId: String) {
        val problem = problemDao.getProblemById(problemId)
        problemDao.deleteProblem(problemId)
        FirebaseSyncManager.deleteFromCloud("problems", problemId)
        logAdminAction(
            actionType = "DELETE_PROBLEM",
            targetId = problemId,
            targetName = problem?.title ?: problemId,
            details = "সমস্যাটি পার্মানেন্টলি ডিলিট করা হয়েছে"
        )
    }

    // ---------------- BIDS ----------------

    fun getBidsForProblem(problemId: String): Flow<List<BidEntity>> = bidDao.getBidsForProblem(problemId)

    fun getBidsBySolver(solverId: String): Flow<List<BidEntity>> = bidDao.getBidsBySolver(solverId)

    fun getBidsForSolver(solverId: String): Flow<List<BidEntity>> = bidDao.getBidsForSolver(solverId)

    fun getAllBids(): Flow<List<BidEntity>> = bidDao.getAllBids()

    fun getAllCancelledBids(): Flow<List<BidEntity>> = bidDao.getAllCancelledBids()

    suspend fun placeBid(
        problem: ProblemEntity,
        solver: UserEntity,
        amount: Double,
        message: String,
        estimatedTime: String
    ): Result<BidEntity> {
        if (problem.isDirectContract) {
            return Result.failure(Exception("সরাসরি চুক্তির কাজে সাধারণ বিড করা যায় না।"))
        }
        val bid = BidEntity(
            id = "BID_${UUID.randomUUID().toString().take(8)}",
            problemId = problem.id,
            solverId = solver.id,
            solverName = solver.name,
            solverPhone = solver.phone,
            solverRating = 5.0,
            amount = amount,
            message = message.trim(),
            estimatedTime = estimatedTime.trim(),
            status = "PENDING",
            createdAt = System.currentTimeMillis()
        )
        bidDao.insertBid(bid)
        FirebaseSyncManager.syncBid(bid)

        // Increment problem bids count
        val updatedProblem = problem.copy(
            bidsCount = problem.bidsCount + 1,
            lastActivityAt = System.currentTimeMillis()
        )
        problemDao.updateProblem(updatedProblem)
        FirebaseSyncManager.syncProblem(updatedProblem)

        // Notify problem owner (User)
        notificationDao.insertNotification(
            NotificationEntity(
                id = "NOTIF_${UUID.randomUUID().toString().take(8)}",
                userId = problem.userId,
                title = "নতুন বিড প্রস্তাব এসেছে!",
                message = "${solver.name} আপনার সমস্যা \"${problem.title}\"-এ ৳${amount.toInt()} প্রস্তাব করেছেন।",
                targetType = "problem",
                targetId = problem.id,
                relatedProblemId = problem.id
            )
        )

        return Result.success(bid)
    }

    suspend fun acceptBid(problem: ProblemEntity, bid: BidEntity) {
        val now = System.currentTimeMillis()
        // Deduct from user's wallet balance whatever amount is available up to bid.amount
        val user = userDao.getUserById(problem.userId)
        val userBalance = user?.balance ?: 0.0
        val walletDeduction = if (userBalance > 0.0) minOf(userBalance, bid.amount) else 0.0
        if (walletDeduction > 0.0) {
            userDao.deductBalance(problem.userId, walletDeduction, now)
            val updatedUser = userDao.getUserById(problem.userId)
            if (updatedUser != null) {
                FirebaseSyncManager.syncUser(updatedUser)
            }
        }

        // Update bid status
        val acceptedBid = bid.copy(status = "ACCEPTED")
        bidDao.updateBid(acceptedBid)

        // Keep all other bids in PENDING (waiting) status so they remain available in the list
        val otherBids = bidDao.getBidsForProblemSync(problem.id)
        otherBids.forEach { other ->
            if (other.id != bid.id && other.status != "CANCELLED") {
                val waitingBid = other.copy(status = "PENDING")
                bidDao.updateBid(waitingBid)
                FirebaseSyncManager.syncBid(waitingBid)
            }
        }

        // Update problem
        val currentRate = problem.appliedCommissionRate ?: resolveCommissionRateForNewJob(bid.solverId)
        val updatedProblem = problem.copy(
            status = "IN_PROGRESS",
            acceptedBidId = bid.id,
            acceptedSolverId = bid.solverId,
            acceptedSolverName = bid.solverName,
            acceptedAmount = bid.amount,
            appliedCommissionRate = currentRate,
            lastActivityAt = now
        )
        problemDao.updateProblem(updatedProblem)
        FirebaseSyncManager.syncProblem(updatedProblem)
        FirebaseSyncManager.syncBid(acceptedBid)

        // Open or update Escrow for this problem
        val existingEscrow = escrowDao.getByProblemId(problem.id)
        if (existingEscrow != null) {
            val updatedEscrow = existingEscrow.copy(
                solverId = bid.solverId,
                baseAmount = bid.amount,
                extraAmount = 0.0,
                status = "HELD",
                releasedAt = null
            )
            escrowDao.insert(updatedEscrow)
            FirebaseSyncManager.syncEscrow(updatedEscrow)
        } else {
            openEscrow(updatedProblem, acceptedBid)
        }
        applyCappedActivityReputation(bid.solverId, "BID_WON", 0.5, problem.id, "বিড জিতে কাজ পেয়েছেন")

        // Notify Solver
        val notif = NotificationEntity(
            id = "NOTIF_${UUID.randomUUID().toString().take(8)}",
            userId = bid.solverId,
            title = "বিড গৃহীত হয়েছে! 🎉",
            message = "${problem.userName} আপনার ৳${bid.amount.toInt()} মূল্যের প্রস্তাব গ্রহণ করেছেন। কাজ শুরু করুন!",
            targetType = "problem",
            targetId = problem.id,
            relatedProblemId = problem.id
        )
        notificationDao.insertNotification(notif)
        FirebaseSyncManager.syncNotification(notif)

        // Post chat message notice
        sendMessage(
            problemId = problem.id,
            senderId = problem.userId,
            receiverId = bid.solverId,
            senderName = problem.userName,
            content = "🎉 আমি আপনার ৳${bid.amount.toInt()} মূল্যের প্রস্তাব গ্রহণ করেছি। কাজ শুরু করুন!"
        )
    }

    suspend fun withdrawBid(bid: BidEntity) {
        val updated = bid.copy(status = "CANCELLED")
        bidDao.updateBid(updated)
        FirebaseSyncManager.syncBid(updated)
    }

    private suspend fun applyCancellationPenalty(solverId: String, problemId: String) {
        applyReputationChange(solverId, "JOB_CANCELLED_BY_SOLVER", -3.0, problemId, "কাজ অ্যাকসেপ্ট করার পর বাতিল করেছেন")
    }

    suspend fun solverCancelAcceptedJob(problem: ProblemEntity, bid: BidEntity) {
        val now = System.currentTimeMillis()
        val updatedBid = bid.copy(status = "CANCELLED")
        bidDao.updateBid(updatedBid)
        FirebaseSyncManager.syncBid(updatedBid)

        val updatedProblem = problem.copy(
            status = "OPEN",
            acceptedBidId = null,
            acceptedSolverId = null,
            acceptedSolverName = null,
            acceptedAmount = null,
            hasReleaseRequest = false,
            releaseRequestExtraAmount = 0.0,
            releaseRequestNote = "",
            releaseRequestedAt = null,
            isDisputed = false,
            disputeReason = null,
            disputeInitiatorId = null,
            lastActivityAt = now
        )
        problemDao.updateProblem(updatedProblem)
        FirebaseSyncManager.syncProblem(updatedProblem)

        // Refund Escrow to User's Wallet Balance
        val escrow = escrowDao.getByProblemId(problem.id)
        val refundAmount = (escrow?.baseAmount ?: (problem.acceptedAmount ?: 0.0)) + (escrow?.extraAmount ?: 0.0)
        if (refundAmount > 0.0) {
            userDao.addBalance(problem.userId, refundAmount, now)
            val updatedUser = userDao.getUserById(problem.userId)
            if (updatedUser != null) {
                FirebaseSyncManager.syncUser(updatedUser)
            }
        }

        if (escrow != null) {
            val updatedEscrow = escrow.copy(status = "REFUNDED", releasedAt = now)
            escrowDao.insert(updatedEscrow)
            FirebaseSyncManager.syncEscrow(updatedEscrow)
        }

        // Restore all other bids back to PENDING so user can select another solver
        val bids = bidDao.getBidsForProblemSync(problem.id)
        bids.forEach { b ->
            if (b.id != bid.id && b.status != "CANCELLED") {
                val restoredBid = b.copy(status = "PENDING")
                bidDao.updateBid(restoredBid)
                FirebaseSyncManager.syncBid(restoredBid)
            }
        }

        applyCancellationPenalty(bid.solverId, problem.id)

        val notif = NotificationEntity(
            id = "NOTIF_${UUID.randomUUID().toString().take(8)}",
            userId = problem.userId,
            title = "সমাধানকারী কাজ বাতিল করেছেন ⚠️",
            message = "\"${problem.title}\" কাজটি ${bid.solverName} বাতিল করেছেন। এসক্রোর ৳${DistanceUtil.toBengaliDigits(refundAmount.toInt().toString())} আপনার ওয়ালেট ব্যালেন্সে রিফান্ড করা হয়েছে এবং সমস্যাটি পুনরায় চালু (OPEN) হয়েছে। আপনি চাইলে নতুন বা পুরনো যেকোনো বিড গ্রহণ করতে পারেন।",
            targetType = "balance",
            targetId = problem.userId,
            relatedProblemId = problem.id
        )
        notificationDao.insertNotification(notif)
        FirebaseSyncManager.syncNotification(notif)

        sendMessage(
            problemId = problem.id,
            senderId = bid.solverId,
            receiverId = problem.userId,
            senderName = bid.solverName,
            content = "❌ সমাধানকারী কাজটির কার্যক্রম বাতিল করেছেন। এসক্রোর অর্থ গ্রাহকের ওয়ালেটে রিফান্ড করা হয়েছে এবং সমস্যাটি পুনরায় উন্মুক্ত (OPEN) হয়েছে।"
        )
    }

    suspend fun requestJobRelease(problem: ProblemEntity, extraAmount: Double, note: String) {
        val now = System.currentTimeMillis()
        val safeExtra = if (extraAmount > 0.0) extraAmount else 0.0
        val updatedProblem = problem.copy(
            hasReleaseRequest = true,
            releaseRequestExtraAmount = safeExtra,
            releaseRequestNote = note.trim(),
            releaseRequestedAt = now,
            lastActivityAt = now
        )
        problemDao.updateProblem(updatedProblem)
        FirebaseSyncManager.syncProblem(updatedProblem)

        // Update escrow extra amount if exists
        if (safeExtra > 0.0) {
            val escrow = escrowDao.getByProblemId(problem.id)
            if (escrow != null) {
                val updatedEscrow = escrow.copy(extraAmount = safeExtra)
                escrowDao.insert(updatedEscrow)
                FirebaseSyncManager.syncEscrow(updatedEscrow)
            }
        }

        // Notify problem owner (User)
        val solverName = problem.acceptedSolverName ?: "সমাধানকারী"
        val baseAmt = problem.acceptedAmount ?: 0.0
        val totalAmt = baseAmt + safeExtra
        val extraText = if (safeExtra > 0.0) " (মূল চুক্তি: ৳${DistanceUtil.toBengaliDigits(baseAmt.toInt().toString())} + অতিরিক্ত: ৳${DistanceUtil.toBengaliDigits(safeExtra.toInt().toString())})" else ""
        val notif = NotificationEntity(
            id = "NOTIF_${UUID.randomUUID().toString().take(8)}",
            userId = problem.userId,
            title = "কাজ সম্পন্ন ও অর্থ রিলিজের অনুরোধ এসেছে! 🔔",
            message = "$solverName \"${problem.title}\" কাজটি সম্পন্ন করেছেন এবং ৳${DistanceUtil.toBengaliDigits(totalAmt.toInt().toString())} রিলিজের অনুরোধ পাঠিয়েছেন$extraText। অনুগ্রহ করে ৪৮ ঘণ্টার মধ্যে যাচাই করে পেমেন্ট রিলিজ করুন।",
            targetType = "problem",
            targetId = problem.id,
            relatedProblemId = problem.id
        )
        notificationDao.insertNotification(notif)
        FirebaseSyncManager.syncNotification(notif)

        // Post chat message notice
        sendMessage(
            problemId = problem.id,
            senderId = problem.acceptedSolverId ?: "SOLVER",
            receiverId = problem.userId,
            senderName = solverName,
            content = "🚀 আমি কাজ সম্পন্ন করেছি এবং পেমেন্ট রিলিজের অনুরোধ পাঠিয়েছি$extraText। নোট: ${note.ifBlank { "সকল কাজ বুঝিয়ে দেওয়া হয়েছে।" }}"
        )
    }

    suspend fun cancelJobReleaseRequest(problem: ProblemEntity) {
        val wasDisputed = problem.isDisputed
        val updatedProblem = if (wasDisputed) {
            problem.copy(
                hasReleaseRequest = false,
                releaseRequestExtraAmount = 0.0,
                releaseRequestNote = "",
                releaseRequestedAt = null,
                isDisputed = false,
                disputeReason = null,
                disputeInitiatorId = null,
                disputeInitiatorRole = null,
                disputedAt = null,
                isAdminInvolvedInChat = false,
                adminAssistanceRequestedBy = null,
                adminAssistanceRequestedAt = null,
                lastActivityAt = System.currentTimeMillis()
            )
        } else {
            problem.copy(
                hasReleaseRequest = false,
                releaseRequestExtraAmount = 0.0,
                releaseRequestNote = "",
                releaseRequestedAt = null,
                lastActivityAt = System.currentTimeMillis()
            )
        }
        problemDao.updateProblem(updatedProblem)
        FirebaseSyncManager.syncProblem(updatedProblem)

        val notifTitle = if (wasDisputed) "বিরোধ বন্ধ ও রিলিজ অনুরোধ প্রত্যাহার" else "রিলিজের অনুরোধ প্রত্যাহার করা হয়েছে"
        val notifMsg = if (wasDisputed) {
            "${problem.acceptedSolverName ?: "সমাধানকারী"} \"${problem.title}\" কাজের বিরোধ বন্ধ করে রিলিজ অনুরোধ প্রত্যাহার করেছেন।"
        } else {
            "${problem.acceptedSolverName ?: "সমাধানকারী"} \"${problem.title}\" কাজের রিলিজ অনুরোধ সাময়িকভাবে প্রত্যাহার করেছেন।"
        }

        val notif = NotificationEntity(
            id = "NOTIF_${UUID.randomUUID().toString().take(8)}",
            userId = problem.userId,
            title = notifTitle,
            message = notifMsg,
            targetType = "problem",
            targetId = problem.id,
            relatedProblemId = problem.id
        )
        notificationDao.insertNotification(notif)
        FirebaseSyncManager.syncNotification(notif)

        val chatContent = if (wasDisputed) {
            "ℹ️ বিরোধ বন্ধ করে রিলিজের অনুরোধটি প্রত্যাহার করা হয়েছে।"
        } else {
            "ℹ️ রিলিজের অনুরোধটি সাময়িকভাবে প্রত্যাহার করা হয়েছে।"
        }

        sendMessage(
            problemId = problem.id,
            senderId = problem.acceptedSolverId ?: "SOLVER",
            receiverId = problem.userId,
            senderName = problem.acceptedSolverName ?: "সমাধানকারী",
            content = chatContent
        )
    }

    suspend fun rejectJobReleaseRequest(problem: ProblemEntity, reason: String = "") {
        val updatedProblem = problem.copy(
            hasReleaseRequest = false,
            releaseRequestExtraAmount = 0.0,
            releaseRequestNote = "",
            releaseRequestedAt = null,
            lastActivityAt = System.currentTimeMillis()
        )
        problemDao.updateProblem(updatedProblem)
        FirebaseSyncManager.syncProblem(updatedProblem)

        // Reset escrow extra amount if needed
        val escrow = escrowDao.getByProblemId(problem.id)
        if (escrow != null && escrow.extraAmount > 0.0) {
            val acceptedCharges = additionalChargeDao.getAllByProblemId(problem.id).firstOrNull()?.filter { it.status == "ACCEPTED" } ?: emptyList()
            val totalAcceptedExtra = acceptedCharges.sumOf { it.amount }
            val updatedEscrow = escrow.copy(extraAmount = totalAcceptedExtra)
            escrowDao.insert(updatedEscrow)
            FirebaseSyncManager.syncEscrow(updatedEscrow)
        }

        val reasonText = if (reason.isNotBlank()) " (কারণ: $reason)" else ""
        val solverId = problem.acceptedSolverId
        if (!solverId.isNullOrBlank()) {
            val notif = NotificationEntity(
                id = "NOTIF_${UUID.randomUUID().toString().take(8)}",
                userId = solverId,
                title = "রিলিজের অনুরোধ প্রত্যাখ্যাত ❌",
                message = "${problem.userName} আপনার \"${problem.title}\" কাজের রিলিজ অনুরোধ প্রত্যাখ্যান করেছেন$reasonText। কাজটি সম্পন্ন বা সংশোধন করে পুনরায় অনুরোধ পাঠাতে পারবেন।",
                targetType = "problem",
                targetId = problem.id,
                relatedProblemId = problem.id
            )
            notificationDao.insertNotification(notif)
            FirebaseSyncManager.syncNotification(notif)

            sendMessage(
                problemId = problem.id,
                senderId = problem.userId,
                receiverId = solverId,
                senderName = problem.userName,
                content = "❌ রিলিজ অনুরোধ প্রত্যাখ্যান করা হয়েছে$reasonText। দয়া করে কাজটি সংশোধন করে পুনরায় জমা দিন।"
            )
        }
    }

    suspend fun raiseDispute(problem: ProblemEntity, userId: String, reason: String) {
        val now = System.currentTimeMillis()
        val isSolver = userId == problem.acceptedSolverId
        val role = if (isSolver) "SOLVER" else "USER"
        val initiatorName = if (isSolver) (problem.acceptedSolverName ?: "সমাধানকারী") else problem.userName
        val updatedProblem = problem.copy(
            isDisputed = true,
            disputeReason = reason.trim(),
            disputeInitiatorId = userId,
            disputeInitiatorRole = role,
            disputedAt = now,
            lastActivityAt = now
        )
        problemDao.updateProblem(updatedProblem)
        FirebaseSyncManager.syncProblem(updatedProblem)

        val targetUserId = if (isSolver) problem.userId else problem.acceptedSolverId
        if (!targetUserId.isNullOrBlank()) {
            val notifTitle = if (isSolver) "⚠️ সমাধানকারী বিরোধ (Dispute) উত্থাপন করেছেন" else "⚠️ কাজের রিলিজ নিয়ে বিরোধ/ডিসপিউট তোলা হয়েছে"
            val notifMsg = if (isSolver) {
                "${initiatorName} \"${problem.title}\" কাজের বিষয়ে বিরোধ (Dispute) তুলেছেন। কারণ: ${reason.trim()}। দয়া করে চ্যাটে আলোচনা করুন।"
            } else {
                "${initiatorName} \"${problem.title}\" কাজের রিলিজ নিয়ে বিরোধ (Dispute) তুলেছেন। কারণ: ${reason.trim()}। দয়া করে চ্যাটে আলোচনা করুন।"
            }
            val notif = NotificationEntity(
                id = "NOTIF_${UUID.randomUUID().toString().take(8)}",
                userId = targetUserId,
                title = notifTitle,
                message = notifMsg,
                targetType = "problem",
                targetId = problem.id,
                relatedProblemId = problem.id
            )
            notificationDao.insertNotification(notif)
            FirebaseSyncManager.syncNotification(notif)
        }

        // Send a dedicated dispute notice message in problem chat
        val receiverId = if (isSolver) problem.userId else (problem.acceptedSolverId ?: "")
        val disputeMsg = MessageEntity(
            id = "MSG_${UUID.randomUUID().toString().take(8)}",
            problemId = problem.id,
            senderId = userId,
            receiverId = receiverId,
            senderName = initiatorName,
            content = "🚨 বিরোধ (Dispute) শুরু হয়েছে: ${reason.trim()}\nঅনুগ্রহ করে চ্যাটে আলোচনার মাধ্যমে বিষয়টি সমাধান করুন। প্রয়োজনে অ্যাডমিন সহায়তা যুক্ত করতে পারেন।",
            timestamp = now,
            isRead = false,
            isDisputeNotice = true
        )
        messageDao.insertMessage(disputeMsg)
        FirebaseSyncManager.syncMessage(disputeMsg)

        val actorLabel = if (isSolver) "সমাধানকারী" else "গ্রাহক"
        logAdminAction(
            actionType = "DISPUTE_RAISED",
            targetId = problem.id,
            targetName = problem.title,
            details = "${actorLabel} (${initiatorName}) বিরোধ তুলেছেন। কারণ: ${reason.trim()}"
        )
    }

    suspend fun requestAdminAssistance(problem: ProblemEntity, requesterId: String, requesterRole: String) {
        val now = System.currentTimeMillis()
        val updatedProblem = problem.copy(
            isAdminInvolvedInChat = true,
            adminAssistanceRequestedBy = requesterRole,
            adminAssistanceRequestedAt = now,
            lastActivityAt = now
        )
        problemDao.updateProblem(updatedProblem)
        FirebaseSyncManager.syncProblem(updatedProblem)

        val roleBangla = if (requesterRole.equals("USER", ignoreCase = true)) "গ্রাহক" else "সমাধানকারী"
        val receiverId = if (requesterRole.equals("USER", ignoreCase = true)) problem.acceptedSolverId ?: "" else problem.userId

        val adminNoticeMsg = MessageEntity(
            id = "MSG_${UUID.randomUUID().toString().take(8)}",
            problemId = problem.id,
            senderId = requesterId,
            receiverId = receiverId,
            senderName = "অ্যাডমিন সাপোর্ট ডেস্ক 🛡️",
            content = "🛡️ $roleBangla অ্যাডমিন সহায়তা চেয়েছেন। অ্যাডমিন টিম দ্রুত এই বিরোধ/চ্যাট পর্যবেক্ষণ করে সহায়তা প্রদান করবেন।",
            timestamp = now,
            isRead = false,
            isAdminMessage = true
        )
        messageDao.insertMessage(adminNoticeMsg)
        FirebaseSyncManager.syncMessage(adminNoticeMsg)

        // Notify Admins
        val adminNotif = NotificationEntity(
            id = "NOTIF_${UUID.randomUUID().toString().take(8)}",
            userId = "admin_broadcast",
            title = "🛡️ নতুন অ্যাডমিন সহায়তা অনুরোধ",
            message = "\"${problem.title}\" কাজে $roleBangla অ্যাডমিন সহায়তার অনুরোধ জানিয়েছেন।",
            targetType = "problem",
            targetId = problem.id,
            relatedProblemId = problem.id
        )
        notificationDao.insertNotification(adminNotif)
        FirebaseSyncManager.syncNotification(adminNotif)

        logAdminAction(
            actionType = "ADMIN_ASSISTANCE_REQUESTED",
            targetId = problem.id,
            targetName = problem.title,
            details = "$roleBangla চ্যাটে অ্যাডমিন সহায়তা চেয়েছেন।"
        )
    }

    suspend fun adminSendMessageToProblemChat(problemId: String, adminUser: UserEntity, content: String) {
        val problem = problemDao.getProblemById(problemId) ?: return
        val now = System.currentTimeMillis()

        // Ensure problem marks admin involved
        val updatedProb = problem.copy(isAdminInvolvedInChat = true, lastActivityAt = now)
        problemDao.updateProblem(updatedProb)
        FirebaseSyncManager.syncProblem(updatedProb)

        val msg = MessageEntity(
            id = "MSG_${UUID.randomUUID().toString().take(8)}",
            problemId = problemId,
            senderId = adminUser.id,
            receiverId = problem.userId,
            senderName = "অ্যাডমিন (${adminUser.name}) 🛡️",
            content = content.trim(),
            timestamp = now,
            isRead = false,
            isAdminMessage = true
        )
        messageDao.insertMessage(msg)
        FirebaseSyncManager.syncMessage(msg)

        // Notify both User and Solver
        val notifUser = NotificationEntity(
            id = "NOTIF_${UUID.randomUUID().toString().take(8)}",
            userId = problem.userId,
            title = "🛡️ অ্যাডমিন বার্তা: ${problem.title}",
            message = "${adminUser.name} (অ্যাডমিন): $content",
            targetType = "problem",
            targetId = problemId,
            relatedProblemId = problemId
        )
        notificationDao.insertNotification(notifUser)
        FirebaseSyncManager.syncNotification(notifUser)

        val solverId = problem.acceptedSolverId
        if (!solverId.isNullOrBlank()) {
            val notifSolver = NotificationEntity(
                id = "NOTIF_${UUID.randomUUID().toString().take(8)}",
                userId = solverId,
                title = "🛡️ অ্যাডমিন বার্তা: ${problem.title}",
                message = "${adminUser.name} (অ্যাডমিন): $content",
                targetType = "problem",
                targetId = problemId,
                relatedProblemId = problemId
            )
            notificationDao.insertNotification(notifSolver)
            FirebaseSyncManager.syncNotification(notifSolver)
        }

        logAdminAction(
            actionType = "ADMIN_CHAT_MESSAGE",
            targetId = problemId,
            targetName = problem.title,
            details = "অ্যাডমিন (${adminUser.name}) মেসেজ দিয়েছেন: $content"
        )
    }

    suspend fun adminResolveDispute(problemId: String, resolution: String, decisionNote: String) {
        val problem = problemDao.getProblemById(problemId) ?: return
        val now = System.currentTimeMillis()

        when (resolution) {
            "RELEASE_TO_SOLVER" -> {
                confirmReleaseAndComplete(problem, includeExtraAmount = (problem.releaseRequestExtraAmount > 0.0))
                val resolvedProb = problemDao.getProblemById(problemId) ?: problem
                val updatedProb = resolvedProb.copy(isDisputed = false, lastActivityAt = now)
                problemDao.updateProblem(updatedProb)
                FirebaseSyncManager.syncProblem(updatedProb)

                sendMessage(
                    problemId = problemId,
                    senderId = "ADMIN",
                    receiverId = problem.userId,
                    senderName = "অ্যাডমিন সিদ্ধান্ত 🛡️",
                    content = "⚖️ অ্যাডমিন সিদ্ধান্ত: বিরোধ সমাধান করে কাজ সম্পন্ন ঘোষণা করা হয়েছে এবং সমাধানকারীকে অর্থ রিলিজ করা হয়েছে। নোট: $decisionNote"
                )
            }
            "SPLIT_SETTLEMENT", "SPLIT_50_50", "SETTLE" -> {
                val escrow = escrowDao.getByProblemId(problemId)
                val baseAmt = escrow?.baseAmount ?: (problem.acceptedAmount ?: 0.0)
                val extraAmt = if (problem.releaseRequestExtraAmount > 0.0) problem.releaseRequestExtraAmount else (escrow?.extraAmount ?: 0.0)
                val totalAmount = baseAmt + extraAmt

                val solverShare = totalAmount * 0.5
                val userRefund = totalAmount * 0.5

                val solverId = problem.acceptedSolverId
                if (!solverId.isNullOrBlank() && solverShare > 0.0) {
                    userDao.addBalance(solverId, solverShare, now)
                    val freshSolver = userDao.getUserById(solverId)
                    if (freshSolver != null) FirebaseSyncManager.syncUser(freshSolver)
                }

                if (userRefund > 0.0) {
                    userDao.addBalance(problem.userId, userRefund, now)
                    val freshUser = userDao.getUserById(problem.userId)
                    if (freshUser != null) FirebaseSyncManager.syncUser(freshUser)
                }

                if (escrow != null) {
                    val updatedEscrow = escrow.copy(
                        extraAmount = extraAmt,
                        status = "RELEASED",
                        releasedAt = now
                    )
                    escrowDao.insert(updatedEscrow)
                    FirebaseSyncManager.syncEscrow(updatedEscrow)
                }

                // Problem is COMPLETED
                val updatedProb = problem.copy(
                    status = "COMPLETED",
                    completedAt = now,
                    isDisputed = false,
                    lastActivityAt = now
                )
                problemDao.updateProblem(updatedProb)
                FirebaseSyncManager.syncProblem(updatedProb)

                // Record transaction
                val trx = TransactionEntity(
                    id = "TRX_${UUID.randomUUID().toString().take(8)}",
                    problemId = problem.id,
                    problemTitle = problem.title,
                    userId = problem.userId,
                    solverId = solverId ?: "",
                    grossAmount = totalAmount,
                    commissionPercent = 0.0,
                    commissionAmount = 0.0,
                    netAmount = solverShare,
                    timestamp = now
                )
                transactionDao.insertTransaction(trx)
                FirebaseSyncManager.syncTransaction(trx)

                notificationDao.insertNotification(
                    NotificationEntity(
                        id = "NOTIF_${UUID.randomUUID().toString().take(8)}",
                        userId = problem.userId,
                        title = "বিরোধ ৫০/৫০ নিষ্পত্তি সম্পন্ন ⚖️",
                        message = "\"${problem.title}\" বিরোধে অ্যাডমিন ৫০/৫০ হারে নিষ্পত্তি করেছেন। ৳${DistanceUtil.toBengaliDigits(userRefund.toInt().toString())} আপনার ওয়ালেটে ফেরত দেওয়া হয়েছে এবং কাজটি সম্পন্ন হয়েছে।",
                        targetType = "balance",
                        targetId = problem.userId,
                        relatedProblemId = problem.id
                    )
                )
                if (!solverId.isNullOrBlank()) {
                    notificationDao.insertNotification(
                        NotificationEntity(
                            id = "NOTIF_${UUID.randomUUID().toString().take(8)}",
                            userId = solverId,
                            title = "বিরোধ ৫০/৫০ নিষ্পত্তি সম্পন্ন ⚖️",
                            message = "\"${problem.title}\" বিরোধে অ্যাডমিন ৫০/৫০ হারে নিষ্পত্তি করেছেন। ৳${DistanceUtil.toBengaliDigits(solverShare.toInt().toString())} আপনার ব্যালেন্সে জমা হয়েছে এবং কাজটি সম্পন্ন হয়েছে।",
                            targetType = "balance",
                            targetId = solverId,
                            relatedProblemId = problem.id
                        )
                    )
                }

                sendMessage(
                    problemId = problemId,
                    senderId = "ADMIN",
                    receiverId = problem.userId,
                    senderName = "অ্যাডমিন সিদ্ধান্ত 🛡️",
                    content = "⚖️ অ্যাডমিন সিদ্ধান্ত: বিরোধ ৫০/৫০ হারে সমঝোতা করে কাজ সম্পন্ন ঘোষণা করা হয়েছে। ৫০% অর্থ সমাধানকারীকে এবং ৫০% অর্থ ক্লায়েন্টকে রিফান্ড করা হয়েছে। নোট: $decisionNote"
                )
            }
            "REFUND_TO_USER" -> {
                val escrow = escrowDao.getByProblemId(problemId)
                val baseAmt = escrow?.baseAmount ?: (problem.acceptedAmount ?: 0.0)
                val extraAmt = escrow?.extraAmount ?: 0.0
                val totalRefund = baseAmt + extraAmt

                if (totalRefund > 0.0) {
                    userDao.addBalance(problem.userId, totalRefund, now)
                    val freshUser = userDao.getUserById(problem.userId)
                    if (freshUser != null) FirebaseSyncManager.syncUser(freshUser)
                }

                if (escrow != null) {
                    val updatedEscrow = escrow.copy(status = "REFUNDED", releasedAt = now)
                    escrowDao.insert(updatedEscrow)
                    FirebaseSyncManager.syncEscrow(updatedEscrow)
                }

                // Post remains / becomes OPEN (চলমান থাকবে আগের মতোই)
                val updatedProb = problem.copy(
                    status = "OPEN",
                    acceptedBidId = null,
                    acceptedSolverId = null,
                    acceptedSolverName = null,
                    acceptedAmount = null,
                    hasReleaseRequest = false,
                    releaseRequestExtraAmount = 0.0,
                    releaseRequestNote = "",
                    releaseRequestedAt = null,
                    isDisputed = false,
                    disputeReason = null,
                    disputeInitiatorId = null,
                    lastActivityAt = now
                )
                problemDao.updateProblem(updatedProb)
                FirebaseSyncManager.syncProblem(updatedProb)

                // Cancel accepted solver's bid, restore all other bids to PENDING
                val bids = bidDao.getBidsForProblemSync(problemId)
                val acceptedBidId = problem.acceptedBidId
                bids.forEach { b ->
                    if (b.id == acceptedBidId || (b.solverId == problem.acceptedSolverId && b.status == "ACCEPTED")) {
                        val cancelledBid = b.copy(status = "CANCELLED")
                        bidDao.updateBid(cancelledBid)
                        FirebaseSyncManager.syncBid(cancelledBid)
                    } else if (b.status != "CANCELLED") {
                        val restoredBid = b.copy(status = "PENDING")
                        bidDao.updateBid(restoredBid)
                        FirebaseSyncManager.syncBid(restoredBid)
                    }
                }

                notificationDao.insertNotification(
                    NotificationEntity(
                        id = "NOTIF_${UUID.randomUUID().toString().take(8)}",
                        userId = problem.userId,
                        title = "রিফান্ড সম্পন্ন ও পোস্টটি পুনরায় উন্মুক্ত ↩️",
                        message = "অ্যাডমিন সিদ্ধান্তক্রমে \"${problem.title}\" কাজের ৳${DistanceUtil.toBengaliDigits(totalRefund.toInt().toString())} আপনার ব্যালেন্সে রিফান্ড করা হয়েছে এবং পোস্টটি পুনরায় সকল বিডের জন্য উন্মুক্ত (OPEN) রাখা হয়েছে।",
                        targetType = "balance",
                        targetId = problem.userId,
                        relatedProblemId = problem.id
                    )
                )

                val solverId = problem.acceptedSolverId
                if (!solverId.isNullOrBlank()) {
                    notificationDao.insertNotification(
                        NotificationEntity(
                            id = "NOTIF_${UUID.randomUUID().toString().take(8)}",
                            userId = solverId,
                            title = "বিরোধ নিষ্পত্তি ও রিফান্ড ℹ️",
                            message = "অ্যাডমিন সিদ্ধান্ত অনুযায়ী \"${problem.title}\" কাজের অর্থ ক্লায়েন্টকে রিফান্ড করা হয়েছে।",
                            targetType = "problem",
                            targetId = problem.id,
                            relatedProblemId = problem.id
                        )
                    )
                }

                sendMessage(
                    problemId = problemId,
                    senderId = "ADMIN",
                    receiverId = problem.userId,
                    senderName = "অ্যাডমিন সিদ্ধান্ত 🛡️",
                    content = "⚖️ অ্যাডমিন সিদ্ধান্ত: ক্লায়েন্টকে সম্পূর্ণ অর্থ রিফান্ড করা হয়েছে এবং সমস্যাটি পুনরায় উন্মুক্ত (OPEN) রাখা হয়েছে। নোট: $decisionNote"
                )
            }
        }

        logAdminAction(
            actionType = "ADMIN_RESOLVE_DISPUTE",
            targetId = problemId,
            targetName = problem.title,
            details = "রেজোলিউশন: $resolution, নোট: $decisionNote"
        )
    }

    suspend fun solverCancelJob(problemId: String, solverId: String, reason: String, reopenAsOpen: Boolean = true) {
        val problem = problemDao.getProblemById(problemId) ?: return
        val now = System.currentTimeMillis()

        // 1. Mark problem cancelled / reset to OPEN if requested
        val updatedProblem = if (reopenAsOpen) {
            problem.copy(
                status = "OPEN",
                acceptedBidId = null,
                acceptedSolverId = null,
                acceptedSolverName = null,
                acceptedAmount = null,
                hasReleaseRequest = false,
                releaseRequestExtraAmount = 0.0,
                releaseRequestNote = "",
                releaseRequestedAt = null,
                isDisputed = false,
                disputeReason = null,
                disputeInitiatorId = null,
                lastActivityAt = now
            )
        } else {
            problem.copy(
                status = "CANCELLED",
                hasReleaseRequest = false,
                releaseRequestExtraAmount = 0.0,
                releaseRequestNote = "",
                releaseRequestedAt = null,
                isDisputed = false,
                disputeReason = null,
                disputeInitiatorId = null,
                lastActivityAt = now
            )
        }
        problemDao.updateProblem(updatedProblem)
        FirebaseSyncManager.syncProblem(updatedProblem)

        // 2. Refund Escrow to User's Wallet Balance
        val escrow = escrowDao.getByProblemId(problemId)
        val refundAmount = (escrow?.baseAmount ?: (problem.acceptedAmount ?: 0.0)) + (escrow?.extraAmount ?: 0.0)
        if (refundAmount > 0.0) {
            userDao.addBalance(problem.userId, refundAmount, now)
            val updatedUser = userDao.getUserById(problem.userId)
            if (updatedUser != null) {
                FirebaseSyncManager.syncUser(updatedUser)
            }
        }

        if (escrow != null) {
            val updatedEscrow = escrow.copy(status = "REFUNDED", releasedAt = now)
            escrowDao.insert(updatedEscrow)
            FirebaseSyncManager.syncEscrow(updatedEscrow)
        }

        // 3. Mark the cancelling solver's accepted bid as CANCELLED, and restore all other bids to PENDING
        val bids = bidDao.getBidsForProblemSync(problemId)
        val acceptedBidId = problem.acceptedBidId
        bids.forEach { bid ->
            if (bid.id == acceptedBidId || (bid.solverId == solverId && bid.status == "ACCEPTED")) {
                val updatedBid = bid.copy(status = "CANCELLED")
                bidDao.insertBid(updatedBid)
                FirebaseSyncManager.syncBid(updatedBid)
            } else if (bid.status != "CANCELLED") {
                val restoredBid = bid.copy(status = "PENDING")
                bidDao.insertBid(restoredBid)
                FirebaseSyncManager.syncBid(restoredBid)
            }
        }

        // 4. Apply penalty to solver
        applyReputationChange(solverId, "JOB_CANCELLED_BY_SOLVER", -3.0, problemId, "কাজ অ্যাকসেপ্ট করার পর বাতিল করেছেন")

        // 5. Notify User
        val notifMessage = if (reopenAsOpen) {
            "সমাধানকারী \"${problem.title}\" কাজটি বাতিল করেছেন (কারণ: ${reason.ifBlank { "পারস্পরিক সমঝোতা" }})। এসক্রোর ৳${DistanceUtil.toBengaliDigits(refundAmount.toInt().toString())} আপনার ওয়ালেট ব্যালেন্সে রিফান্ড করা হয়েছে এবং সমস্যাটি পুনরায় উন্মুক্ত (OPEN) করা হয়েছে। আপনি চাইলে অন্য কোনো সমাধানকারীর বিড গ্রহণ করতে পারেন।"
        } else {
            "সমাধানকারী \"${problem.title}\" কাজটি বাতিল করেছেন (কারণ: ${reason.ifBlank { "পারস্পরিক সমঝোতা" }})। এসক্রোর ৳${DistanceUtil.toBengaliDigits(refundAmount.toInt().toString())} আপনার ওয়ালেট ব্যালেন্সে রিফান্ড করা হয়েছে এবং সমস্যাটির কার্যক্রম বাতিল করা হয়েছে।"
        }

        val notif = NotificationEntity(
            id = "NOTIF_${UUID.randomUUID().toString().take(8)}",
            userId = problem.userId,
            title = "সমাধানকারী কাজ বাতিল করেছেন ⚠️",
            message = notifMessage,
            targetType = "balance",
            targetId = problem.userId,
            relatedProblemId = problem.id
        )
        notificationDao.insertNotification(notif)
        FirebaseSyncManager.syncNotification(notif)

        // 6. Send message in chat
        val chatContent = if (reopenAsOpen) {
            "❌ সমাধানকারী কাজটির কার্যক্রম বাতিল করেছেন। এসক্রোর অর্থ গ্রাহকের ওয়ালেটে রিফান্ড করা হয়েছে এবং সমস্যাটি পুনরায় উন্মুক্ত (OPEN) হয়েছে।"
        } else {
            "❌ সমাধানকারী কাজটির কার্যক্রম বাতিল করেছেন। এসক্রোর অর্থ গ্রাহকের ওয়ালেটে রিফান্ড করা হয়েছে।"
        }

        sendMessage(
            problemId = problemId,
            senderId = solverId.ifBlank { "SOLVER" },
            receiverId = problem.userId,
            senderName = problem.acceptedSolverName ?: "সমাধানকারী",
            content = chatContent
        )

        logAdminAction(
            actionType = "SOLVER_CANCEL_JOB",
            targetId = problemId,
            targetName = problem.title,
            details = "সমাধানকারী কাজ বাতিল করেছেন (কারণ: $reason), পোস্ট পুনরায় OPEN"
        )
    }

    suspend fun userDeleteProblem(problemId: String, userId: String) {
        val problem = problemDao.getProblemById(problemId)
            ?: throw IllegalStateException("সমস্যাটি পাওয়া যায়নি।")

        if (problem.userId != userId) {
            throw IllegalStateException("আপনি শুধুমাত্র আপনার নিজের পোস্ট ডিলিট করতে পারবেন।")
        }

        if (problem.status != "OPEN" || problem.acceptedBidId != null || !problem.acceptedSolverId.isNullOrBlank()) {
            throw IllegalStateException("চলমান বা বিড গৃহীত হওয়া কাজ ডিলিট করা সম্ভব নয়।")
        }

        val now = System.currentTimeMillis()
        val updatedProblem = problem.copy(
            isUserDeleted = true,
            lastActivityAt = now
        )
        problemDao.updateProblem(updatedProblem)
        FirebaseSyncManager.syncProblem(updatedProblem)

        // Mark all bids for this problem as CANCELLED
        val bids = bidDao.getBidsForProblem(problemId).firstOrNull() ?: emptyList()
        bids.forEach { bid ->
            val updatedBid = bid.copy(status = "CANCELLED")
            bidDao.insertBid(updatedBid)
            FirebaseSyncManager.syncBid(updatedBid)
        }

        logAdminAction(
            actionType = "USER_DELETE_PROBLEM",
            targetId = problemId,
            targetName = problem.title,
            details = "ইউজার $userId তার ওপেন পোস্টটি ডিলিট করেছেন।"
        )
    }

    suspend fun checkAndProcess48HourAutoReleases() {
        val now = System.currentTimeMillis()
        val allProbs = problemDao.getAllProblems().firstOrNull() ?: emptyList()
        val pendingAutoReleases = allProbs.filter { prob ->
            (prob.status == "IN_PROGRESS" || prob.status == "OPEN") &&
            !prob.acceptedSolverId.isNullOrBlank() &&
            prob.hasReleaseRequest &&
            prob.releaseRequestedAt != null &&
            !prob.isDisputed &&
            (now - (prob.releaseRequestedAt ?: 0L)) >= (48L * 60 * 60 * 1000L) // 48 Hours
        }

        for (prob in pendingAutoReleases) {
            try {
                // Auto-confirm release to solver
                confirmReleaseAndComplete(prob, includeExtraAmount = (prob.releaseRequestExtraAmount > 0.0))

                // Deduct 10 reputation points from the user for negligence in responding within 48 hours
                applyReputationChange(
                    userId = prob.userId,
                    eventType = "USER_RELEASE_TIMEOUT_PENALTY",
                    scoreChange = -10.0,
                    problemId = prob.id,
                    note = "৪৮ ঘণ্টার মধ্যে রিলিজ রিকোয়েস্টে সাড়া না দেওয়ায় অবহেলার কারণে ১০ পয়েন্ট কর্তন"
                )

                // Notify User
                val userNotif = NotificationEntity(
                    id = "NOTIF_${UUID.randomUUID().toString().take(8)}",
                    userId = prob.userId,
                    title = "⏰ স্বয়ংক্রিয় রিলিজ ও রেপুটেশন পেনাল্টি (-১০)",
                    message = "\"${prob.title}\" কাজে সমাধানকারীর রিলিজ অনুরোধের পর ৪৮ ঘণ্টার মধ্যে কোনো সাড়া না দেওয়ায় অর্থ স্বয়ংক্রিয়ভাবে রিলিজ হয়েছে এবং অবহেলার কারণে আপনার রেপুটেশন থেকে ১০ পয়েন্ট কাটা হয়েছে।",
                    targetType = "problem",
                    targetId = prob.id,
                    relatedProblemId = prob.id
                )
                notificationDao.insertNotification(userNotif)
                FirebaseSyncManager.syncNotification(userNotif)

                // Notify Solver
                val solverId = prob.acceptedSolverId!!
                val solverNotif = NotificationEntity(
                    id = "NOTIF_${UUID.randomUUID().toString().take(8)}",
                    userId = solverId,
                    title = "⏰ ৪৮ ঘণ্টা পর স্বয়ংক্রিয় পেমেন্ট রিলিজ সম্পন্ন! 🎉",
                    message = "\"${prob.title}\" কাজে গ্রাহক ৪৮ ঘণ্টা সাড়া না দেওয়ায় অর্থ স্বয়ংক্রিয়ভাবে আপনার ব্যালেন্সে জমা করা হয়েছে।",
                    targetType = "balance",
                    targetId = solverId,
                    relatedProblemId = prob.id
                )
                notificationDao.insertNotification(solverNotif)
                FirebaseSyncManager.syncNotification(solverNotif)

                logAdminAction(
                    actionType = "AUTO_RELEASE_48_HOURS",
                    targetId = prob.id,
                    targetName = prob.title,
                    details = "৪৮ ঘণ্টা সময় অতিক্রান্ত হওয়ায় স্বয়ংক্রিয় রিলিজ ও গ্রাহকের ১০ পয়েন্ট জরিমানা"
                )
            } catch (e: Exception) {
                Log.e("SomadhanRepo", "Auto-release failed for problem ${prob.id}: ${e.message}")
            }
        }
    }

    suspend fun confirmReleaseAndComplete(
        problem: ProblemEntity,
        includeExtraAmount: Boolean,
        stars: Int = 0,
        reviewComment: String = ""
    ) {
        val completedAt = System.currentTimeMillis()
        val escrow = escrowDao.getByProblemId(problem.id)
        val extraAmt = if (includeExtraAmount && problem.releaseRequestExtraAmount > 0.0) {
            problem.releaseRequestExtraAmount
        } else {
            escrow?.extraAmount ?: (if (includeExtraAmount) problem.releaseRequestExtraAmount else 0.0)
        }
        val updatedProblem = problem.copy(
            status = "COMPLETED",
            completedAt = completedAt,
            hasReleaseRequest = true,
            releaseRequestExtraAmount = extraAmt,
            lastActivityAt = completedAt
        )
        problemDao.updateProblem(updatedProblem)
        FirebaseSyncManager.syncProblem(updatedProblem)

        val solverId = problem.acceptedSolverId ?: return

        applyReputationChange(solverId, "JOB_COMPLETED", 2.0, problem.id, "কাজ সম্পন্ন করেছেন")
        applyReputationChange(problem.userId, "JOB_COMPLETED", 2.0, problem.id, "কাজ শেষ পর্যন্ত সম্পন্ন করিয়েছেন")

        val baseAmt = escrow?.baseAmount ?: (problem.acceptedAmount ?: 0.0)
        val grossAmount = baseAmt + extraAmt

        // Centralized Commission Calculation
        val breakdown = calculateCommissionBreakdown(
            problem = problem,
            solverId = solverId,
            baseAmount = baseAmt,
            extraAmount = extraAmt
        )
        val commissionAmount = breakdown.totalCommission
        val netAmount = breakdown.netAmount
        val commSetting = if (grossAmount > 0.0) (commissionAmount / grossAmount) * 100.0 else 0.0

        // Add net earnings to Solver's balance (Atomic Cloud + Local)
        FirebaseSyncManager.incrementUserBalance(solverId, netAmount)
        userDao.addBalance(solverId, netAmount, completedAt)
        val freshSolver = userDao.getUserById(solverId)
        if (freshSolver != null) {
            FirebaseSyncManager.syncUser(freshSolver)
        }

        // Update Escrow
        if (escrow != null) {
            val updatedEscrow = escrow.copy(
                extraAmount = extraAmt,
                status = "RELEASED",
                releasedAt = completedAt
            )
            escrowDao.insert(updatedEscrow)
            FirebaseSyncManager.syncEscrow(updatedEscrow)
        } else {
            releaseEscrow(problem.id)
        }

        // Insert Transaction Record
        val trx = TransactionEntity(
            id = "TRX_${UUID.randomUUID().toString().take(8)}",
            problemId = problem.id,
            problemTitle = problem.title,
            userId = problem.userId,
            solverId = solverId,
            grossAmount = grossAmount,
            commissionPercent = commSetting,
            commissionAmount = commissionAmount,
            netAmount = netAmount,
            timestamp = completedAt,
            baseAmount = baseAmt,
            extraAmount = extraAmt,
            baseCommissionAmount = breakdown.baseCommission,
            extraCommissionAmount = breakdown.extraCommission,
            extraCommissionApplied = breakdown.extraCommissionApplied,
            wasFreeQuotaJob = breakdown.wasFreeQuotaJob
        )
        transactionDao.insertTransaction(trx)
        FirebaseSyncManager.syncTransaction(trx)

        // Notify Solver of payment & completion
        val extraNoteText = if (extraAmt > 0.0) " (অতিরিক্ত বিল ৳${DistanceUtil.toBengaliDigits(extraAmt.toInt().toString())} সহ)" else if (problem.releaseRequestExtraAmount > 0.0 && !includeExtraAmount) " (গ্রাহক মূল চুক্তি ৳${DistanceUtil.toBengaliDigits(baseAmt.toInt().toString())} অনুমোদন করেছেন)" else ""
        val solverNotif = NotificationEntity(
            id = "NOTIF_${UUID.randomUUID().toString().take(8)}",
            userId = solverId,
            title = "কাজ সম্পন্ন ও পেমেন্ট জমা! ৳${DistanceUtil.toBengaliDigits(netAmount.toInt().toString())}",
            message = "\"${problem.title}\" কাজটি সম্পন্ন হয়েছে$extraNoteText। প্ল্যাটফর্ম কমিশন (${DistanceUtil.toBengaliDigits(commSetting.toInt().toString())}%) বাদে ৳${DistanceUtil.toBengaliDigits(netAmount.toInt().toString())} আপনার ব্যালেন্সে যোগ হয়েছে।",
            targetType = "balance",
            targetId = solverId,
            relatedProblemId = problem.id
        )
        notificationDao.insertNotification(solverNotif)
        FirebaseSyncManager.syncNotification(solverNotif)

        // Post chat message notice
        val releaseChatContent = if (extraAmt > 0.0) {
            "🎉 কাজ সম্পন্ন ও অনুমোদন করা হয়েছে! মূল চুক্তি ও অতিরিক্ত বিলসহ মোট ৳${DistanceUtil.toBengaliDigits(grossAmount.toInt().toString())} রিলিজ করা হলো।"
        } else {
            "🎉 কাজ সম্পন্ন ও অনুমোদন করা হয়েছে! মোট ৳${DistanceUtil.toBengaliDigits(grossAmount.toInt().toString())} রিলিজ করা হলো।"
        }
        sendMessage(
            problemId = problem.id,
            senderId = problem.userId,
            receiverId = solverId,
            senderName = problem.userName,
            content = releaseChatContent
        )

        if (stars > 0) {
            submitUserRatingForSolver(problem, stars, reviewComment)
        }
    }

    suspend fun markProblemCompleted(
        problem: ProblemEntity
    ) {
        confirmReleaseAndComplete(problem, includeExtraAmount = true)
    }

    suspend fun markProblemCompleted(problem: ProblemEntity, stars: Int, reviewComment: String) {
        confirmReleaseAndComplete(problem, includeExtraAmount = true, stars = stars, reviewComment = reviewComment)
    }

    suspend fun markProblemSeen(problemId: String, role: String) {
        val problem = problemDao.getProblemById(problemId) ?: return
        val now = System.currentTimeMillis()
        val updatedProblem = if (role.equals("SOLVER", ignoreCase = true)) {
            problem.copy(solverLastSeenAt = now)
        } else {
            problem.copy(userLastSeenAt = now)
        }
        problemDao.updateProblem(updatedProblem)
        FirebaseSyncManager.syncProblem(updatedProblem)
    }

    // ---------------- MESSAGING ----------------

    fun getMessagesForProblem(problemId: String): Flow<List<MessageEntity>> = messageDao.getMessagesForProblem(problemId)

    fun getAllUserMessages(userId: String): Flow<List<MessageEntity>> = messageDao.getAllUserMessages(userId)

    fun getAllMessagesFlow(): Flow<List<MessageEntity>> = messageDao.getAllMessagesFlow()

    fun getUnreadMessagesCount(userId: String): Flow<Int> = messageDao.getUnreadMessagesCountForUser(userId)

    fun getUnreadMessagesCountForProblem(problemId: String, userId: String): Flow<Int> =
        messageDao.getUnreadMessagesCountForProblem(problemId, userId)

    suspend fun markMessagesAsReadForProblem(problemId: String, userId: String) {
        messageDao.markMessagesAsReadForProblem(problemId, userId)
        FirebaseSyncManager.syncMessagesMarkRead(problemId, userId)
    }

    suspend fun sendMessage(
        problemId: String,
        senderId: String,
        receiverId: String,
        senderName: String,
        content: String,
        fileUrl: String? = null,
        fileName: String? = null,
        fileType: String? = null,
        isDirectContractProposal: Boolean = false,
        directContractBudget: Double? = null,
        directContractDuration: String? = null
    ): MessageEntity {
        val msg = MessageEntity(
            id = "MSG_${UUID.randomUUID().toString().take(8)}",
            problemId = problemId,
            senderId = senderId,
            receiverId = receiverId,
            senderName = senderName,
            content = content.trim(),
            timestamp = System.currentTimeMillis(),
            isRead = false,
            fileUrl = fileUrl,
            fileName = fileName,
            fileType = fileType,
            isDirectContractProposal = isDirectContractProposal,
            directContractBudget = directContractBudget,
            directContractDuration = directContractDuration
        )
        messageDao.insertMessage(msg)
        FirebaseSyncManager.syncMessage(msg)
        val prob = problemDao.getProblemById(problemId)
        if (prob != null) {
            val updatedProb = prob.copy(lastActivityAt = msg.timestamp)
            problemDao.updateProblem(updatedProb)
            FirebaseSyncManager.syncProblem(updatedProb)
        }
        return msg
    }

    fun setTypingStatus(problemId: String, userId: String, isTyping: Boolean) {
        FirebaseSyncManager.setTypingStatus(problemId, userId, isTyping)
    }

    val typingStatusMap = FirebaseSyncManager.typingStatusMap

    suspend fun adminDeleteMessage(messageId: String) {
        messageDao.deleteMessage(messageId)
        FirebaseSyncManager.deleteFromCloud("messages", messageId)
        logAdminAction(
            actionType = "DELETE_MESSAGE",
            targetId = messageId,
            targetName = "মেসেজ ($messageId)",
            details = "অ্যাডমিন কর্তৃক মেসেজ মুছে ফেলা হয়েছে"
        )
    }

    // ---------------- RATINGS ----------------

    fun getAllRatings(): Flow<List<RatingEntity>> = ratingDao.getAllRatings()

    fun getRatingsForSolver(solverId: String): Flow<List<RatingEntity>> = ratingDao.getRatingsForSolver(solverId)

    fun getRatingsByUserId(userId: String): Flow<List<RatingEntity>> = ratingDao.getRatingsByUserId(userId)

    fun getRatingsReceivedBySolver(solverId: String): Flow<List<RatingEntity>> = ratingDao.getRatingsReceivedBySolver(solverId)

    fun getRatingsReceivedByUser(userId: String): Flow<List<RatingEntity>> = ratingDao.getRatingsReceivedByUser(userId)

    fun getRatingsGivenByUser(userId: String): Flow<List<RatingEntity>> = ratingDao.getRatingsGivenByUser(userId)

    fun getRatingsGivenBySolver(solverId: String): Flow<List<RatingEntity>> = ratingDao.getRatingsGivenBySolver(solverId)

    fun getAllRatingsReceivedByPerson(personId: String): Flow<List<RatingEntity>> = ratingDao.getAllRatingsReceivedByPerson(personId)

    suspend fun adminDeleteRating(ratingId: String) {
        ratingDao.deleteRating(ratingId)
        FirebaseSyncManager.deleteFromCloud("ratings", ratingId)
        logAdminAction(
            actionType = "DELETE_RATING",
            targetId = ratingId,
            targetName = "রিভিউ ($ratingId)",
            details = "অ্যাডমিন কর্তৃক রিভিউ মুছে ফেলা হয়েছে"
        )
    }

    suspend fun submitUserRatingForSolver(problem: ProblemEntity, stars: Int, comment: String) {
        val solverId = problem.acceptedSolverId ?: return
        val solverName = problem.acceptedSolverName ?: "সমাধানকারী"

        // Duplicate আটকাতে: এই problem-এ এই দিক থেকে আগে থেকেই রেটিং আছে কিনা চেক করো
        val existing = ratingDao.getRatingsForSolver(solverId).firstOrNull()
            ?.any { it.problemId == problem.id && it.raterRole == "USER" } ?: false
        if (existing) return

        val now = System.currentTimeMillis()
        val rating = RatingEntity(
            id = "RATING_${UUID.randomUUID().toString().take(8)}",
            problemId = problem.id,
            problemTitle = problem.title,
            userId = problem.userId,
            userName = problem.userName,
            solverId = solverId,
            solverName = solverName,
            stars = stars,
            comment = comment.trim(),
            createdAt = now,
            raterRole = "USER"
        )
        ratingDao.insertRating(rating)
        FirebaseSyncManager.syncRating(rating)

        val prob = problemDao.getProblemById(problem.id)
        if (prob != null) {
            val updatedProb = prob.copy(lastActivityAt = now)
            problemDao.updateProblem(updatedProb)
            FirebaseSyncManager.syncProblem(updatedProb)
        }

        val starBonus = when (stars) {
            5 -> 1.5
            4 -> 0.5
            else -> -1.0
        }
        applyReputationChange(solverId, "RATING_BONUS", starBonus, problem.id, "${stars} স্টার রেটিং পেয়েছেন")
    }

    suspend fun submitSolverRatingForUser(problem: ProblemEntity, stars: Int, comment: String) {
        val solverId = problem.acceptedSolverId ?: return
        val solver = userDao.getUserById(solverId) ?: return

        // Duplicate আটকাতে: এই problem-এ এই দিক থেকে আগে থেকেই রেটিং আছে কিনা চেক করো
        val existing = ratingDao.getRatingsForSolver(solverId).firstOrNull()
            ?.any { it.problemId == problem.id && it.raterRole == "SOLVER" } ?: false
        if (existing) return

        val now = System.currentTimeMillis()
        val rating = RatingEntity(
            id = "RATING_${UUID.randomUUID().toString().take(8)}",
            problemId = problem.id,
            problemTitle = problem.title,
            userId = problem.userId,
            userName = problem.userName,
            solverId = solverId,
            solverName = solver.name,
            stars = stars,
            comment = comment,
            raterRole = "SOLVER"
        )
        ratingDao.insertRating(rating)
        FirebaseSyncManager.syncRating(rating)

        val prob = problemDao.getProblemById(problem.id)
        if (prob != null) {
            val updatedProb = prob.copy(lastActivityAt = now)
            problemDao.updateProblem(updatedProb)
            FirebaseSyncManager.syncProblem(updatedProb)
        }
    }

    // ---------------- NOTIFICATIONS ----------------

    fun getNotificationsForUser(userId: String): Flow<List<NotificationEntity>> = notificationDao.getNotificationsForUser(userId)

    fun getAllNotifications(): Flow<List<NotificationEntity>> = notificationDao.getAllNotificationsFlow()

    fun getUnreadNotificationCount(userId: String): Flow<Int> = notificationDao.getUnreadCount(userId)

    fun getUnreadProblemNotificationCount(userId: String): Flow<Int> = notificationDao.getUnreadProblemNotificationsFlow(userId)

    suspend fun getUnreadCountForUser(userId: String): Int = notificationDao.getUnreadCountForUser(userId)

    suspend fun markAllNotificationsAsRead(userId: String) = notificationDao.markAllAsRead(userId)

    suspend fun markNotificationAsRead(notificationId: String) = notificationDao.markAsRead(notificationId)

    suspend fun sendManualNotification(
        targetRole: String, // "ALL", "USER", "SOLVER"
        title: String,
        message: String,
        targetType: String = "general",
        scheduledFor: Long? = null
    ): Int {
        val users = when (targetRole.uppercase()) {
            "USER" -> userDao.getUsersByRole("USER")
            "SOLVER" -> userDao.getUsersByRole("SOLVER")
            else -> userDao.getAllUsersList()
        }
        if (users.isEmpty()) return 0

        val timestamp = System.currentTimeMillis()
        val notifs = users.map { u ->
            NotificationEntity(
                id = "NOTIF_ADMIN_${UUID.randomUUID().toString().take(8)}",
                userId = u.id,
                title = title.trim(),
                message = message.trim(),
                timestamp = timestamp,
                isRead = false,
                targetType = targetType,
                targetId = null,
                relatedProblemId = null,
                scheduledFor = scheduledFor
            )
        }
        notificationDao.insertNotifications(notifs)
        notifs.forEach { FirebaseSyncManager.syncNotification(it) }
        logAdminAction(
            actionType = "SEND_NOTIFICATION",
            targetId = targetRole,
            targetName = "টার্গেট: $targetRole",
            details = "শিরোনাম: $title (${notifs.size} জনকে পাঠানো হয়েছে${if (scheduledFor != null) ", শিডিউল করা" else ""})"
        )
        return notifs.size
    }

    suspend fun deleteScheduledNotification(title: String, scheduledFor: Long?, timestamp: Long) {
        if (scheduledFor != null) {
            notificationDao.deleteScheduledNotificationGroup(title.trim(), scheduledFor)
        } else {
            notificationDao.deleteNotificationGroup(title.trim(), timestamp)
        }
        FirebaseSyncManager.deleteMatchingFromCloud("notifications", "title", title.trim())
        logAdminAction(
            actionType = "DELETE_NOTIFICATION",
            targetId = title,
            targetName = title,
            details = "বিজ্ঞপ্তি মুছে ফেলা/বাতিল করা হয়েছে"
        )
    }

    suspend fun deleteNotificationGroup(title: String, timestamp: Long) {
        notificationDao.deleteNotificationGroup(title.trim(), timestamp)
        FirebaseSyncManager.deleteMatchingFromCloud("notifications", "title", title.trim())
        logAdminAction(
            actionType = "DELETE_NOTIFICATION",
            targetId = title,
            targetName = title,
            details = "বিজ্ঞপ্তি মুছে ফেলা হয়েছে"
        )
    }

    // ---------------- KYC ----------------

    suspend fun submitKyc(
        user: UserEntity,
        firstName: String,
        lastName: String,
        address: String,
        documentType: String,
        documentNumber: String,
        docFrontUri: String,
        docBackUri: String,
        selfieUri: String
    ) {
        val updated = user.copy(
            kycFirstName = firstName.trim(),
            kycLastName = lastName.trim(),
            kycAddress = address.trim(),
            kycDocumentType = documentType.trim(),
            kycDocumentNumber = documentNumber.trim(),
            kycDocumentFrontImage = docFrontUri,
            kycDocumentBackImage = docBackUri,
            kycSelfieImage = selfieUri,
            kycStatus = "pending",
            isKycVerified = false, // Critical Rule 10.2: NEVER auto-verify!
            kycSubmissionDate = System.currentTimeMillis(),
            updatedAt = System.currentTimeMillis()
        )
        userDao.updateUser(updated)
        FirebaseSyncManager.syncUser(updated)

        notificationDao.insertNotification(
            NotificationEntity(
                id = "NOTIF_${UUID.randomUUID().toString().take(8)}",
                userId = user.id,
                title = "KYC আবেদন গৃহীত হয়েছে",
                message = "আপনার KYC ভেরিফিকেশন আবেদন অ্যাডমিন পর্যালোচনার জন্য জমা হয়েছে। শীঘ্রই স্ট্যাটাস জানানো হবে।",
                targetType = "kyc",
                targetId = user.id
            )
        )
    }

    suspend fun adminApproveKyc(userId: String) {
        val user = userDao.getUserById(userId) ?: return
        val wasAlreadyVerified = user.isKycVerified
        val updated = user.copy(
            isKycVerified = true,
            kycStatus = "verified",
            updatedAt = System.currentTimeMillis()
        )
        userDao.updateUser(updated)
        FirebaseSyncManager.syncUser(updated)

        val notif = NotificationEntity(
            id = "NOTIF_${UUID.randomUUID().toString().take(8)}",
            userId = userId,
            title = "KYC ভেরিফিকেশন সফল! ✅",
            message = "অভিনন্দন! আপনার KYC আবেদন অনুমোদিত হয়েছে এবং আপনার প্রোফাইল ভেরিফাইড হয়েছে। এখন সব পোস্টে বিড করতে পারবেন।",
            targetType = "kyc",
            targetId = userId
        )
        notificationDao.insertNotification(notif)
        FirebaseSyncManager.syncNotification(notif)

        if (!wasAlreadyVerified) {
            applyReputationChange(userId, "KYC_VERIFIED", 5.0, null, "KYC ভেরিফাই সম্পন্ন")
        }

        logAdminAction(
            actionType = "APPROVE_KYC",
            targetId = userId,
            targetName = user.name,
            details = "KYC অনুমোদন করা হয়েছে এবং একাউন্ট ভেরিফাই করা হয়েছে"
        )
    }

    suspend fun adminRejectKyc(userId: String, reason: String) {
        val user = userDao.getUserById(userId) ?: return
        val updated = user.copy(
            isKycVerified = false,
            kycStatus = "rejected",
            kycRejectReason = reason,
            updatedAt = System.currentTimeMillis()
        )
        userDao.updateUser(updated)
        FirebaseSyncManager.syncUser(updated)

        val notif = NotificationEntity(
            id = "NOTIF_${UUID.randomUUID().toString().take(8)}",
            userId = userId,
            title = "KYC আবেদন বাতিল হয়েছে",
            message = "আপনার KYC আবেদন বাতিল হয়েছে। কারণ: $reason। অনুগ্রহ করে পুনরায় সঠিক তথ্য ও ছবি জমা দিন।",
            targetType = "kyc",
            targetId = userId
        )
        notificationDao.insertNotification(notif)
        FirebaseSyncManager.syncNotification(notif)

        logAdminAction(
            actionType = "REJECT_KYC",
            targetId = userId,
            targetName = user.name,
            details = "বাতিলের কারণ: $reason"
        )
    }

    suspend fun adminRevokeKyc(userId: String, reason: String) {
        val user = userDao.getUserById(userId) ?: return
        userDao.revokeKyc(userId, reason, System.currentTimeMillis())
        val updated = userDao.getUserById(userId)
        if (updated != null) {
            FirebaseSyncManager.syncUser(updated)
        }

        val notif = NotificationEntity(
            id = "NOTIF_${UUID.randomUUID().toString().take(8)}",
            userId = userId,
            title = "KYC ভেরিফিকেশন প্রত্যাহার করা হয়েছে",
            message = "আপনার KYC ভেরিফিকেশন প্রত্যাহার করা হয়েছে। কারণ: $reason",
            targetType = "kyc",
            targetId = userId
        )
        notificationDao.insertNotification(notif)
        FirebaseSyncManager.syncNotification(notif)

        logAdminAction(
            actionType = "REVOKE_KYC",
            targetId = userId,
            targetName = user.name,
            details = "ভেরিফিকেশন প্রত্যাহার: $reason"
        )
    }

    suspend fun adminUpdateKycInfo(
        userId: String,
        docNumber: String,
        firstName: String,
        lastName: String,
        address: String
    ) {
        val user = userDao.getUserById(userId) ?: return
        userDao.updateKycInfo(userId, docNumber, firstName, lastName, address)
        val updated = userDao.getUserById(userId)
        if (updated != null) {
            FirebaseSyncManager.syncUser(updated)
        }

        logAdminAction(
            actionType = "UPDATE_KYC_INFO",
            targetId = userId,
            targetName = user.name,
            details = "ডকুমেন্ট: $docNumber, নাম: $firstName $lastName, ঠিকানা: $address"
        )
    }

    suspend fun adminResetKycToPending(userId: String) {
        val user = userDao.getUserById(userId) ?: return
        userDao.resetKycToPending(userId, System.currentTimeMillis())
        val updated = userDao.getUserById(userId)
        if (updated != null) {
            FirebaseSyncManager.syncUser(updated)
        }

        logAdminAction(
            actionType = "RESET_KYC_PENDING",
            targetId = userId,
            targetName = user.name,
            details = "আবেদন পুনরায় বিবেচনা করতে পেন্ডিং তালিকায় নেওয়া হয়েছে"
        )
    }

    // ---------------- WITHDRAWALS ----------------

    fun getWithdrawalsForSolver(solverId: String): Flow<List<WithdrawalEntity>> = withdrawalDao.getWithdrawalsForSolver(solverId)

    fun getAllWithdrawals(): Flow<List<WithdrawalEntity>> = withdrawalDao.getAllWithdrawals()

    suspend fun requestWithdrawal(
        solver: UserEntity,
        amount: Double,
        method: String,
        accountNumber: String,
        bankName: String?,
        branchName: String?,
        accountHolderName: String?
    ): Result<WithdrawalEntity> {
        val minWithdrawal = platformSettingDao.getSetting("min_withdrawal")?.toDoubleOrNull() ?: 100.0
        if (amount < minWithdrawal) {
            return Result.failure(Exception("সর্বনিম্ন উত্তোলনের পরিমাণ ৳${DistanceUtil.toBengaliDigits(minWithdrawal.toInt().toString())}।"))
        }
        if (amount > solver.balance) {
            return Result.failure(Exception("আপনার অ্যাকাউন্টে পর্যাপ্ত ব্যালেন্স নেই। বর্তমান ব্যালেন্স: ৳${DistanceUtil.toBengaliDigits(solver.balance.toInt().toString())}"))
        }

        val withdrawal = WithdrawalEntity(
            id = "WITHDRAW_${UUID.randomUUID().toString().take(8)}",
            solverId = solver.id,
            solverName = solver.name,
            amount = amount,
            method = method,
            accountNumber = accountNumber,
            bankName = bankName,
            branchName = branchName,
            accountHolderName = accountHolderName,
            status = "PENDING",
            createdAt = System.currentTimeMillis()
        )
        withdrawalDao.insertWithdrawal(withdrawal)
        FirebaseSyncManager.syncWithdrawal(withdrawal)

        // Deduct balance
        userDao.deductBalance(solver.id, amount)
        val freshSolver = userDao.getUserById(solver.id)
        if (freshSolver != null) {
            FirebaseSyncManager.syncUser(freshSolver)
        }

        notificationDao.insertNotification(
            NotificationEntity(
                id = "NOTIF_${UUID.randomUUID().toString().take(8)}",
                userId = solver.id,
                title = "উইথড্র রিকোয়েস্ট জমা হয়েছে",
                message = "৳${DistanceUtil.toBengaliDigits(amount.toInt().toString())} উত্তোলনের আবেদন জমা হয়েছে ($method: $accountNumber)। অ্যাডমিন অনুমোদন সাপেক্ষে টাকা পাঠানো হবে।",
                targetType = "balance",
                targetId = solver.id
            )
        )

        return Result.success(withdrawal)
    }

    suspend fun updateWithdrawalStatus(withdrawal: WithdrawalEntity, status: String, trxId: String? = null) {
        val updated = if (status == "REJECTED") {
            withdrawal.copy(status = status, rejectionReason = trxId)
        } else {
            withdrawal.copy(status = status, trxId = trxId)
        }
        withdrawalDao.updateWithdrawal(updated)
        FirebaseSyncManager.syncWithdrawal(updated)

        if (status == "COMPLETED") {
            applyCappedActivityReputation(withdrawal.solverId, "WITHDRAWAL_COMPLETED", 0.3, null, "সফলভাবে উইথড্র সম্পন্ন করেছেন")
            notificationDao.insertNotification(
                NotificationEntity(
                    id = "NOTIF_${UUID.randomUUID().toString().take(8)}",
                    userId = withdrawal.solverId,
                    title = "টাকা পাঠানো সম্পন্ন! ৳${DistanceUtil.toBengaliDigits(withdrawal.amount.toInt().toString())} 💸",
                    message = "আপনার ৳${DistanceUtil.toBengaliDigits(withdrawal.amount.toInt().toString())} উত্তোলনের পেমেন্ট (${withdrawal.method}) সম্পন্ন হয়েছে। TrxID: ${trxId ?: "N/A"}",
                    targetType = "balance",
                    targetId = withdrawal.solverId
                )
            )
        } else if (status == "REJECTED") {
            // Refund balance
            userDao.addBalance(withdrawal.solverId, withdrawal.amount)
            val freshSolver = userDao.getUserById(withdrawal.solverId)
            if (freshSolver != null) {
                FirebaseSyncManager.syncUser(freshSolver)
            }
            notificationDao.insertNotification(
                NotificationEntity(
                    id = "NOTIF_${UUID.randomUUID().toString().take(8)}",
                    userId = withdrawal.solverId,
                    title = "উইথড্র আবেদন বাতিল ও ব্যালেন্স রিফান্ড",
                    message = "আপনার ৳${DistanceUtil.toBengaliDigits(withdrawal.amount.toInt().toString())} উত্তোলনের আবেদন বাতিল করা হয়েছে এবং অর্থ আপনার ব্যালেন্সে ফিরিয়ে দেওয়া হয়েছে।" +
                        (if (!trxId.isNullOrBlank()) " কারণ: $trxId" else ""),
                    targetType = "balance",
                    targetId = withdrawal.solverId
                )
            )
        }

        logAdminAction(
            actionType = "UPDATE_WITHDRAWAL_STATUS",
            targetId = withdrawal.id,
            targetName = withdrawal.solverName,
            details = "স্ট্যাটাস: $status, পরিমাণ: ৳${withdrawal.amount.toInt()}, মেথড: ${withdrawal.method}${if (trxId != null) (if (status == "REJECTED") ", কারণ: $trxId" else ", TrxID: $trxId") else ""}"
        )
    }

    // ---------------- TRANSACTIONS & SETTINGS ----------------

    fun getAllTransactions(): Flow<List<TransactionEntity>> = transactionDao.getAllTransactions()

    fun getTransactionsForUser(userId: String): Flow<List<TransactionEntity>> = transactionDao.getTransactionsForUser(userId)

    fun getTransactionsForSolver(solverId: String): Flow<List<TransactionEntity>> = transactionDao.getTransactionsForSolver(solverId)

    fun getEscrowsForUser(userId: String): Flow<List<EscrowEntity>> = escrowDao.getEscrowsForUser(userId)

    fun getEscrowsForSolver(solverId: String): Flow<List<EscrowEntity>> = escrowDao.getEscrowsForSolver(solverId)

    fun getAllEscrows(): Flow<List<EscrowEntity>> = escrowDao.getAllEscrows()

    fun getEscrowByProblemIdFlow(problemId: String): Flow<EscrowEntity?> = escrowDao.getEscrowByProblemIdFlow(problemId)

    fun getAllSettings(): Flow<List<PlatformSettingEntity>> = platformSettingDao.getAllSettings()

    suspend fun updateSetting(key: String, value: String) {
        val entity = PlatformSettingEntity(key, value)
        platformSettingDao.insertSetting(entity)
        FirebaseSyncManager.syncPlatformSetting(entity)
        logAdminAction(
            actionType = "UPDATE_SETTING",
            targetId = key,
            targetName = key,
            details = "মান পরিবর্তন: $value"
        )
    }

    suspend fun updatePlatformSetting(key: String, value: String) {
        val entity = PlatformSettingEntity(key, value)
        platformSettingDao.insertSetting(entity)
        FirebaseSyncManager.syncPlatformSetting(entity)
        logAdminAction(
            actionType = "UPDATE_SETTING",
            targetId = key,
            targetName = key,
            details = "মান পরিবর্তন: $value"
        )
    }

    suspend fun deleteUser(userId: String) {
        val user = userDao.getUserById(userId)
        userDao.deleteUser(userId)
        FirebaseSyncManager.deleteFromCloud("users", userId)
        logAdminAction(
            actionType = "DELETE_USER",
            targetId = userId,
            targetName = user?.name ?: userId,
            details = "ইউজার অ্যাকাউন্ট স্থায়ীভাবে ডিলিট করা হয়েছে"
        )
    }

    suspend fun adminSetBanned(userId: String, banned: Boolean) {
        val now = System.currentTimeMillis()
        userDao.setBannedStatus(userId, banned, now)
        val user = userDao.getUserById(userId)
        if (user != null) {
            FirebaseSyncManager.syncUser(user)
            if (banned) {
                applyReputationChange(userId, "ADMIN_BANNED", -25.0, null, "অ্যাডমিন কর্তৃক অ্যাকাউন্ট ব্যান হওয়ায় রেপুটেশন হ্রাস")
            }
            val notif = NotificationEntity(
                id = "NOTIF_${UUID.randomUUID().toString().take(8)}",
                userId = userId,
                title = if (banned) "অ্যাকাউন্ট স্থগিত (Banned) করা হয়েছে" else "অ্যাকাউন্ট সক্রিয় করা হয়েছে",
                message = if (banned) "আপনার অ্যাকাউন্টটি অ্যাডমিন কর্তৃক সাময়িকভাবে স্থগিত (Banned) করা হয়েছে।" else "আপনার অ্যাকাউন্টের স্থগিতাদেশ তুলে নেওয়া হয়েছে।",
                targetType = "role",
                targetId = userId
            )
            notificationDao.insertNotification(notif)
            FirebaseSyncManager.syncNotification(notif)
        }
        logAdminAction(
            actionType = if (banned) "BAN_USER" else "UNBAN_USER",
            targetId = userId,
            targetName = user?.name ?: userId,
            details = if (banned) "ব্যবহারকারীকে ব্যান করা হয়েছে" else "ব্যবহারকারীর ব্যান প্রত্যাহার করা হয়েছে"
        )
    }

    suspend fun adminSetRestricted(userId: String, restricted: Boolean) {
        val now = System.currentTimeMillis()
        userDao.setRestrictedStatus(userId, restricted, now)
        val user = userDao.getUserById(userId)
        if (user != null) {
            FirebaseSyncManager.syncUser(user)
            if (restricted) {
                applyReputationChange(userId, "ADMIN_RESTRICTED", -10.0, null, "অ্যাডমিন কর্তৃক অ্যাকাউন্ট সীমাবদ্ধ (Restricted) হওয়ায় রেপুটেশন হ্রাস")
            }
            val notif = NotificationEntity(
                id = "NOTIF_${UUID.randomUUID().toString().take(8)}",
                userId = userId,
                title = if (restricted) "অ্যাকাউন্ট সীমাবদ্ধ (Restricted) করা হয়েছে" else "অ্যাকাউন্টের সীমাবদ্ধতা তুলে নেওয়া হয়েছে",
                message = if (restricted) "আপনার অ্যাকাউন্টটিতে রেস্ট্রিকশন দেওয়া হয়েছে। কিছু ফিচার সীমিত থাকতে পারে।" else "আপনার অ্যাকাউন্টের সীমাবদ্ধতা সফলভাবে প্রত্যাহার করা হয়েছে।",
                targetType = "role",
                targetId = userId
            )
            notificationDao.insertNotification(notif)
            FirebaseSyncManager.syncNotification(notif)
        }
        logAdminAction(
            actionType = if (restricted) "RESTRICT_USER" else "UNRESTRICT_USER",
            targetId = userId,
            targetName = user?.name ?: userId,
            details = if (restricted) "ব্যবহারকারীকে সীমাবদ্ধ (Restricted) করা হয়েছে" else "সীমাবদ্ধতা প্রত্যাহার করা হয়েছে"
        )
    }

    suspend fun adminSetVerifiedBadge(userId: String, verified: Boolean) {
        userDao.setVerifiedBadge(userId, verified)
        val user = userDao.getUserById(userId)
        if (user != null) {
            FirebaseSyncManager.syncUser(user)
        }
        logAdminAction(
            actionType = if (verified) "ADD_VERIFIED_BADGE" else "REMOVE_VERIFIED_BADGE",
            targetId = userId,
            targetName = user?.name ?: userId,
            details = if (verified) "ভেরিফাইড ব্লু ব্যাজ প্রদান করা হয়েছে" else "ভেরিফাইড ব্যাজ অপসারণ করা হয়েছে"
        )
    }

    suspend fun adminAdjustBalance(userId: String, amount: Double, isAddition: Boolean, reason: String) {
        val now = System.currentTimeMillis()
        if (isAddition) {
            userDao.addBalance(userId, amount, now)
        } else {
            userDao.deductBalance(userId, amount, now)
        }
        val user = userDao.getUserById(userId)
        if (user != null) {
            FirebaseSyncManager.syncUser(user)
            val notif = NotificationEntity(
                id = "NOTIF_${UUID.randomUUID().toString().take(8)}",
                userId = userId,
                title = if (isAddition) "ব্যালেন্স যোগ করা হয়েছে ৳${amount.toInt()}" else "ব্যালেন্স কর্তন করা হয়েছে ৳${amount.toInt()}",
                message = "অ্যাডমিন কর্তৃক আপনার ব্যালেন্স ${if (isAddition) "যোগ" else "কর্তন"} করা হয়েছে। কারণ: $reason",
                targetType = "balance",
                targetId = userId
            )
            notificationDao.insertNotification(notif)
            FirebaseSyncManager.syncNotification(notif)
        }
        logAdminAction(
            actionType = if (isAddition) "ADD_BALANCE" else "DEDUCT_BALANCE",
            targetId = userId,
            targetName = user?.name ?: userId,
            details = "${if (isAddition) "যোগ" else "কর্তন"}: ৳${amount.toInt()}, কারণ: $reason"
        )
    }

    suspend fun adminChangeRole(userId: String, newRole: String) {
        val user = userDao.getUserById(userId) ?: return
        val updated = user.copy(
            role = newRole,
            hasUserRole = user.hasUserRole || newRole == "USER",
            hasSolverRole = user.hasSolverRole || newRole == "SOLVER",
            updatedAt = System.currentTimeMillis()
        )
        userDao.updateUser(updated)
        FirebaseSyncManager.syncUser(updated)
        val notif = NotificationEntity(
            id = "NOTIF_${UUID.randomUUID().toString().take(8)}",
            userId = userId,
            title = "অ্যাকাউন্ট রোল পরিবর্তন",
            message = "আপনার অ্যাকাউন্ট রোল পরিবর্তন করে '$newRole' করা হয়েছে।",
            targetType = "role",
            targetId = userId
        )
        notificationDao.insertNotification(notif)
        FirebaseSyncManager.syncNotification(notif)
        logAdminAction(
            actionType = "CHANGE_ROLE",
            targetId = userId,
            targetName = user.name,
            details = "নতুন রোল: $newRole"
        )
    }

    suspend fun adminResetUserPassword(userId: String, newPlainPassword: String) {
        val hashedPassword = PasswordHasher.hash(newPlainPassword)
        val now = System.currentTimeMillis()
        userDao.resetPassword(userId, hashedPassword, now)
        val user = userDao.getUserById(userId)
        if (user != null) {
            FirebaseSyncManager.syncUser(user)
            val notif = NotificationEntity(
                id = "NOTIF_${UUID.randomUUID().toString().take(8)}",
                userId = userId,
                title = "পাসওয়ার্ড রিসেট করা হয়েছে 🔒",
                message = "অ্যাডমিন কর্তৃক আপনার অ্যাকাউন্টের পাসওয়ার্ড রিসেট করা হয়েছে।",
                targetType = "role",
                targetId = userId
            )
            notificationDao.insertNotification(notif)
            FirebaseSyncManager.syncNotification(notif)
        }
        logAdminAction(
            actionType = "RESET_PASSWORD",
            targetId = userId,
            targetName = user?.name ?: userId,
            details = "নতুন পাসওয়ার্ড সেট করা হয়েছে"
        )
    }

    suspend fun adminAdjustReputation(userId: String, scoreChange: Double, note: String) {
        applyReputationChange(
            userId = userId,
            eventType = "ADMIN_ADJUSTMENT",
            scoreChange = scoreChange,
            problemId = null,
            note = note.ifBlank { "অ্যাডমিন কর্তৃক রেপুটেশন সমন্বয়" }
        )
        val user = userDao.getUserById(userId)
        logAdminAction(
            actionType = "ADJUST_REPUTATION",
            targetId = userId,
            targetName = user?.name ?: userId,
            details = "স্কোর পরিবর্তন: ${if (scoreChange >= 0) "+$scoreChange" else "$scoreChange"}, নোট: $note"
        )
    }

    suspend fun adminUpdateProblemStatus(problemId: String, status: String) {
        problemDao.adminUpdateStatus(problemId, status)
        val problem = problemDao.getProblemById(problemId)
        if (problem != null) {
            FirebaseSyncManager.syncProblem(problem)
            val notif = NotificationEntity(
                id = "NOTIF_${UUID.randomUUID().toString().take(8)}",
                userId = problem.userId,
                title = "সমস্যার স্ট্যাটাস আপডেট",
                message = "\"${problem.title}\" সমস্যার স্ট্যাটাস পরিবর্তন করে '$status' করা হয়েছে।",
                targetType = "problem",
                targetId = problem.id,
                relatedProblemId = problem.id
            )
            notificationDao.insertNotification(notif)
            FirebaseSyncManager.syncNotification(notif)
        }
        logAdminAction(
            actionType = "UPDATE_PROBLEM_STATUS",
            targetId = problemId,
            targetName = problem?.title ?: problemId,
            details = "নতুন স্ট্যাটাস: $status"
        )
    }

    suspend fun adminUpdateProblemBudget(problemId: String, minBudget: Double, maxBudget: Double) {
        problemDao.adminUpdateBudget(problemId, minBudget, maxBudget)
        val problem = problemDao.getProblemById(problemId)
        if (problem != null) {
            FirebaseSyncManager.syncProblem(problem)
            notificationDao.insertNotification(
                NotificationEntity(
                    id = "NOTIF_${UUID.randomUUID().toString().take(8)}",
                    userId = problem.userId,
                    title = "বাজেট পরিবর্তন করা হয়েছে",
                    message = "\"${problem.title}\" সমস্যার বাজেট ৳${minBudget.toInt()} - ৳${maxBudget.toInt()} হিসেবে পুনর্নির্ধারণ করা হয়েছে।",
                    targetType = "problem",
                    targetId = problem.id,
                    relatedProblemId = problem.id
                )
            )
        }
        logAdminAction(
            actionType = "UPDATE_PROBLEM_BUDGET",
            targetId = problemId,
            targetName = problem?.title ?: problemId,
            details = "বাজেট: ৳${minBudget.toInt()} - ৳${maxBudget.toInt()}"
        )
    }

    suspend fun adminReassignSolver(problemId: String, solverId: String, solverName: String) {
        problemDao.adminReassignSolver(problemId, solverId, solverName)
        val problem = problemDao.getProblemById(problemId)
        if (problem != null) {
            FirebaseSyncManager.syncProblem(problem)
            notificationDao.insertNotification(
                NotificationEntity(
                    id = "NOTIF_${UUID.randomUUID().toString().take(8)}",
                    userId = solverId,
                    title = "নতুন সমস্যা অ্যাসাইন করা হয়েছে",
                    message = "অ্যাডমিন কর্তৃক আপনাকে \"${problem.title}\" সমস্যার দায়িত্ব দেওয়া হয়েছে।",
                    targetType = "problem",
                    targetId = problem.id,
                    relatedProblemId = problem.id
                )
            )
            notificationDao.insertNotification(
                NotificationEntity(
                    id = "NOTIF_${UUID.randomUUID().toString().take(8)}",
                    userId = problem.userId,
                    title = "সমাধানকারী পরিবর্তন করা হয়েছে",
                    message = "আপনার সমস্যা \"${problem.title}\"-এ সমাধানকারী হিসেবে $solverName-কে নির্ধারণ করা হয়েছে।",
                    targetType = "problem",
                    targetId = problem.id,
                    relatedProblemId = problem.id
                )
            )
        }
        logAdminAction(
            actionType = "REASSIGN_SOLVER",
            targetId = problemId,
            targetName = problem?.title ?: problemId,
            details = "নতুন সমাধানকারী: $solverName ($solverId)"
        )
    }

    suspend fun adminRejectBid(bidId: String) {
        bidDao.adminRejectBid(bidId)
        val bid = bidDao.getBidById(bidId)
        if (bid != null) {
            FirebaseSyncManager.syncBid(bid.copy(status = "REJECTED"))
            notificationDao.insertNotification(
                NotificationEntity(
                    id = "NOTIF_${UUID.randomUUID().toString().take(8)}",
                    userId = bid.solverId,
                    title = "বিড বাতিল (Rejected) করা হয়েছে",
                    message = "অ্যাডমিন কর্তৃক আপনার ৳${bid.amount.toInt()} মূল্যের বিডটি বাতিল করা হয়েছে।",
                    targetType = "bid",
                    targetId = bid.id,
                    relatedProblemId = bid.problemId
                )
            )
        }
        logAdminAction(
            actionType = "REJECT_BID",
            targetId = bidId,
            targetName = bid?.solverName ?: bidId,
            details = "বিড বাতিল করা হয়েছে (৳${bid?.amount?.toInt() ?: 0})"
        )
    }

    // ---------------- ESCROW ----------------

    suspend fun openEscrow(problem: ProblemEntity, bid: BidEntity): EscrowEntity {
        val escrow = EscrowEntity(
            id = "ESCROW_${UUID.randomUUID().toString().take(8)}",
            problemId = problem.id,
            problemTitle = problem.title,
            userId = problem.userId,
            solverId = bid.solverId,
            baseAmount = bid.amount
        )
        escrowDao.insert(escrow)
        FirebaseSyncManager.syncEscrow(escrow)

        notificationDao.insertNotification(
            NotificationEntity(
                id = "NOTIF_${UUID.randomUUID().toString().take(8)}",
                userId = problem.userId,
                title = "Escrow-এ টাকা সুরক্ষিত হয়েছে 🔒",
                message = "${problem.title}-এর জন্য ৳${bid.amount.toInt()} Escrow-তে হোল্ড করা হয়েছে। কাজ সম্পন্ন হলে Solver-কে পরিশোধ করা হবে।",
                targetType = "escrow",
                targetId = escrow.id,
                relatedProblemId = problem.id
            )
        )
        return escrow
    }

    suspend fun addToEscrow(problemId: String, amount: Double) {
        escrowDao.addExtraAmount(problemId, amount)
        val updated = escrowDao.getByProblemId(problemId)
        if (updated != null) {
            FirebaseSyncManager.syncEscrow(updated)
        }
    }

    suspend fun releaseEscrow(problemId: String): EscrowEntity? {
        val escrow = escrowDao.getByProblemId(problemId) ?: return null
        val now = System.currentTimeMillis()
        escrowDao.updateStatus(problemId, "RELEASED", now)
        val updated = escrow.copy(status = "RELEASED", releasedAt = now)
        FirebaseSyncManager.syncEscrow(updated)
        return updated
    }

    suspend fun adminReleaseEscrow(escrow: EscrowEntity) {
        val now = System.currentTimeMillis()
        val totalGrossAmount = escrow.baseAmount + escrow.extraAmount
        val problem = problemDao.getProblemById(escrow.problemId)
        val dummyProblem = problem ?: ProblemEntity(
            id = escrow.problemId,
            userId = escrow.userId,
            userName = "",
            userPhone = "",
            userAddress = "",
            title = escrow.problemTitle,
            description = "",
            categoryId = "",
            categoryName = "",
            isPhysical = false,
            latitude = 0.0,
            longitude = 0.0,
            minBudget = escrow.baseAmount,
            maxBudget = escrow.baseAmount,
            urgency = "সাধারণ",
            acceptedAmount = escrow.baseAmount,
            appliedCommissionRate = platformSettingDao.getSetting("commission_percent")?.toDoubleOrNull() ?: 10.0
        )
        val breakdown = calculateCommissionBreakdown(
            problem = dummyProblem,
            solverId = escrow.solverId,
            baseAmount = escrow.baseAmount,
            extraAmount = escrow.extraAmount
        )
        val commissionAmount = breakdown.totalCommission
        val netPayout = breakdown.netAmount
        val activePlatformRate = if (totalGrossAmount > 0.0) (commissionAmount / totalGrossAmount) * 100.0 else 0.0

        escrowDao.releaseEscrow(escrow.id, now)
        FirebaseSyncManager.syncEscrow(escrow.copy(status = "RELEASED", releasedAt = now))

        FirebaseSyncManager.incrementUserBalance(escrow.solverId, netPayout)
        userDao.addBalance(escrow.solverId, netPayout, now)
        val freshSolver = userDao.getUserById(escrow.solverId)
        if (freshSolver != null) {
            FirebaseSyncManager.syncUser(freshSolver)
        }

        // Insert Transaction Record
        val trx = TransactionEntity(
            id = "TRX_${UUID.randomUUID().toString().take(8)}",
            problemId = escrow.problemId,
            problemTitle = escrow.problemTitle,
            userId = escrow.userId,
            solverId = escrow.solverId,
            grossAmount = totalGrossAmount,
            commissionPercent = activePlatformRate,
            commissionAmount = commissionAmount,
            netAmount = netPayout,
            timestamp = now,
            baseAmount = escrow.baseAmount,
            extraAmount = escrow.extraAmount,
            baseCommissionAmount = breakdown.baseCommission,
            extraCommissionAmount = breakdown.extraCommission,
            extraCommissionApplied = breakdown.extraCommissionApplied,
            wasFreeQuotaJob = breakdown.wasFreeQuotaJob
        )
        transactionDao.insertTransaction(trx)
        FirebaseSyncManager.syncTransaction(trx)

        val solverNotif = NotificationEntity(
            id = "NOTIF_${UUID.randomUUID().toString().take(8)}",
            userId = escrow.solverId,
            title = "অ্যাডমিন কর্তৃক Escrow রিলিজ! ৳${netPayout.toInt()}",
            message = "${escrow.problemTitle}-এর Escrow থেকে প্ল্যাটফর্ম কমিশন (${DistanceUtil.toBengaliDigits(activePlatformRate.toInt().toString())}%) বাদে ৳${netPayout.toInt()} আপনার ব্যালেন্সে জমা করা হয়েছে।",
            targetType = "balance",
            targetId = escrow.solverId,
            relatedProblemId = escrow.problemId
        )
        notificationDao.insertNotification(solverNotif)
        FirebaseSyncManager.syncNotification(solverNotif)

        val userNotif = NotificationEntity(
            id = "NOTIF_${UUID.randomUUID().toString().take(8)}",
            userId = escrow.userId,
            title = "Escrow পেমেন্ট প্রদান সম্পন্ন",
            message = "অ্যাডমিন প্যানেল থেকে ${escrow.problemTitle}-এর Escrow ৳${totalGrossAmount.toInt()} সমাধানকারীকে প্রদান করা হয়েছে (কমিশন কর্তনসহ)।",
            targetType = "escrow",
            targetId = escrow.id,
            relatedProblemId = escrow.problemId
        )
        notificationDao.insertNotification(userNotif)
        FirebaseSyncManager.syncNotification(userNotif)

        logAdminAction(
            actionType = "RELEASE_ESCROW",
            targetId = escrow.id,
            targetName = escrow.problemTitle,
            details = "মোট: ৳${totalGrossAmount.toInt()}, কমিশন: ৳${commissionAmount.toInt()}, পেআউট: ৳${netPayout.toInt()}"
        )
    }

    suspend fun adminRefundEscrow(escrow: EscrowEntity) {
        val now = System.currentTimeMillis()
        escrowDao.refundEscrow(escrow.id, now)
        FirebaseSyncManager.syncEscrow(escrow.copy(status = "REFUNDED", releasedAt = now))
        val totalAmount = escrow.baseAmount + escrow.extraAmount
        userDao.addBalance(escrow.userId, totalAmount, now)
        val freshUser = userDao.getUserById(escrow.userId)
        if (freshUser != null) {
            FirebaseSyncManager.syncUser(freshUser)
        }

        // Reset problem to OPEN and clear accepted solver/bid details
        val problem = problemDao.getProblemById(escrow.problemId)
        if (problem != null) {
            val acceptedBidId = problem.acceptedBidId
            val updatedProblem = problem.copy(
                status = "OPEN",
                acceptedBidId = null,
                acceptedSolverId = null,
                acceptedSolverName = null,
                acceptedAmount = null,
                lastActivityAt = now
            )
            problemDao.updateProblem(updatedProblem)
            FirebaseSyncManager.syncProblem(updatedProblem)

            // Cancel the accepted bid if present
            if (!acceptedBidId.isNullOrBlank()) {
                val bid = bidDao.getBidById(acceptedBidId)
                if (bid != null && bid.status != "CANCELLED") {
                    val updatedBid = bid.copy(status = "CANCELLED")
                    bidDao.updateBid(updatedBid)
                    FirebaseSyncManager.syncBid(updatedBid)
                }
            } else {
                val bids = bidDao.getBidsForProblemSync(escrow.problemId)
                bids.filter { it.solverId == escrow.solverId && it.status == "ACCEPTED" }.forEach { b ->
                    val updatedBid = b.copy(status = "CANCELLED")
                    bidDao.updateBid(updatedBid)
                    FirebaseSyncManager.syncBid(updatedBid)
                }
            }
        }

        // Apply reputation penalty to solver for not completing / abandonment
        applyReputationChange(
            userId = escrow.solverId,
            eventType = "JOB_CANCELLED_BY_SOLVER",
            scoreChange = -3.0,
            problemId = escrow.problemId,
            note = "কাজ অ্যাকসেপ্ট করার পর সলভার সাড়া দেননি, অ্যাডমিন কর্তৃক রিফান্ড"
        )

        val userNotif = NotificationEntity(
            id = "NOTIF_${UUID.randomUUID().toString().take(8)}",
            userId = escrow.userId,
            title = "Escrow টাকা রিফান্ড সম্পন্ন! ৳${totalAmount.toInt()}",
            message = "${escrow.problemTitle}-এর Escrow থেকে ৳${totalAmount.toInt()} আপনার ওয়ালেটে ফেরত দেওয়া হয়েছে এবং সমস্যাটি পুনরায় OPEN করা হয়েছে।",
            targetType = "balance",
            targetId = escrow.userId,
            relatedProblemId = escrow.problemId
        )
        notificationDao.insertNotification(userNotif)
        FirebaseSyncManager.syncNotification(userNotif)

        val solverNotif = NotificationEntity(
            id = "NOTIF_${UUID.randomUUID().toString().take(8)}",
            userId = escrow.solverId,
            title = "Escrow বাতিল ও রিফান্ড",
            message = "${escrow.problemTitle}-এর Escrow তহবিল গ্রাহককে রিফান্ড করা হয়েছে এবং কাজটি বাতিল করা হয়েছে।",
            targetType = "escrow",
            targetId = escrow.id,
            relatedProblemId = escrow.problemId
        )
        notificationDao.insertNotification(solverNotif)
        FirebaseSyncManager.syncNotification(solverNotif)

        logAdminAction(
            actionType = "REFUND_ESCROW",
            targetId = escrow.id,
            targetName = escrow.problemTitle,
            details = "মোট: ৳${totalAmount.toInt()} গ্রাহকের ব্যালেন্সে রিফান্ড করা হয়েছে, সমস্যা OPEN করা হয়েছে"
        )
    }

    fun getEscrowForProblem(problemId: String) = escrowDao.getEscrowByProblemIdFlow(problemId)
    fun getAllHeldEscrows() = escrowDao.getAllHeldEscrows()
    fun getAllRefundedEscrows() = escrowDao.getAllRefundedEscrows()
    fun getTotalHeldEscrowAmount() = escrowDao.getTotalHeldAmount()
    fun getAllAdditionalCharges() = additionalChargeDao.getAllAdditionalCharges()
 
     // ---------------- ADDITIONAL CHARGES ----------------

    suspend fun requestAdditionalCharge(problem: ProblemEntity, solverId: String, reason: String, amount: Double) {
        val existingPending = additionalChargeDao.getPendingByProblemId(problem.id).firstOrNull() ?: emptyList()
        if (existingPending.any { it.solverId == solverId }) {
            throw IllegalStateException("ইতোমধ্যে একটি অতিরিক্ত বিলের অনুরোধ পর্যালোচনায় রয়েছে। ব্যবহারকারী সিদ্ধান্ত নিলে পুনরায় অনুরোধ করতে পারবেন।")
        }

        val now = System.currentTimeMillis()
        val charge = AdditionalChargeEntity(
            id = "EXTRA_${UUID.randomUUID().toString().take(8)}",
            problemId = problem.id,
            solverId = solverId,
            userId = problem.userId,
            reason = reason,
            amount = amount
        )
        additionalChargeDao.insert(charge)
        FirebaseSyncManager.syncAdditionalCharge(charge)

        val updatedProblem = problem.copy(lastActivityAt = now)
        problemDao.updateProblem(updatedProblem)
        FirebaseSyncManager.syncProblem(updatedProblem)

        val solverName = problem.acceptedSolverName ?: "সমাধানকারী"
        val formattedAmount = DistanceUtil.toBengaliDigits(amount.toInt().toString())

        val notif = NotificationEntity(
            id = "NOTIF_${UUID.randomUUID().toString().take(8)}",
            userId = problem.userId,
            title = "অতিরিক্ত বিল অনুরোধ",
            message = "${problem.title}-এর জন্য ৳$formattedAmount অতিরিক্ত বিল অনুরোধ করা হয়েছে। কারণ: $reason",
            targetType = "additional_charge",
            targetId = charge.id,
            relatedProblemId = problem.id
        )
        notificationDao.insertNotification(notif)
        FirebaseSyncManager.syncNotification(notif)

        // Post chat message notice
        sendMessage(
            problemId = problem.id,
            senderId = solverId,
            receiverId = problem.userId,
            senderName = solverName,
            content = "💰 আমি ৳$formattedAmount অতিরিক্ত বিলের অনুরোধ পাঠিয়েছি। কারণ: $reason"
        )
    }

    suspend fun respondToAdditionalCharge(charge: AdditionalChargeEntity, accept: Boolean) {
        val respondedAt = System.currentTimeMillis()
        val newStatus = if (accept) "ACCEPTED" else "REJECTED"
        additionalChargeDao.updateStatus(charge.id, newStatus, respondedAt)
        FirebaseSyncManager.syncAdditionalCharge(charge.copy(status = newStatus, respondedAt = respondedAt))

        val prob = problemDao.getProblemById(charge.problemId)
        if (prob != null) {
            val updatedProb = prob.copy(lastActivityAt = respondedAt)
            problemDao.updateProblem(updatedProb)
            FirebaseSyncManager.syncProblem(updatedProb)
        }

        if (accept) {
            val user = userDao.getUserById(charge.userId)
            val userBalance = user?.balance ?: 0.0
            val walletDeduction = if (userBalance > 0.0) minOf(userBalance, charge.amount) else 0.0
            if (walletDeduction > 0.0) {
                userDao.deductBalance(charge.userId, walletDeduction, respondedAt)
                val updatedUser = userDao.getUserById(charge.userId)
                if (updatedUser != null) {
                    FirebaseSyncManager.syncUser(updatedUser)
                }
            }
            addToEscrow(charge.problemId, charge.amount)
            applyCappedPerProblemReputation(
                userId = charge.solverId,
                eventType = "EXTRA_CHARGE_VIA_APP",
                rawChange = (1.0 + (charge.amount / 500.0 * 0.5)).coerceAtMost(3.0),
                problemId = charge.problemId,
                note = "App-এর মাধ্যমে অতিরিক্ত বিল আদায় করেছেন"
            )
            applyCappedPerProblemReputation(
                userId = charge.userId,
                eventType = "EXTRA_CHARGE_ACCEPTED",
                rawChange = 0.5,
                problemId = charge.problemId,
                note = "অতিরিক্ত বিল ন্যায্যভাবে গ্রহণ করেছেন"
            )
        }

        val formattedAmount = DistanceUtil.toBengaliDigits(charge.amount.toInt().toString())

        val notif = NotificationEntity(
            id = "NOTIF_${UUID.randomUUID().toString().take(8)}",
            userId = charge.solverId,
            title = if (accept) "অতিরিক্ত বিল অনুরোধ গৃহীত হয়েছে ✅" else "অতিরিক্ত বিল অনুরোধ প্রত্যাখ্যান হয়েছে ❌",
            message = "৳$formattedAmount বিলের অনুরোধ ${if (accept) "গৃহীত" else "প্রত্যাখ্যান"} হয়েছে।",
            targetType = "additional_charge",
            targetId = charge.id,
            relatedProblemId = charge.problemId
        )
        notificationDao.insertNotification(notif)
        FirebaseSyncManager.syncNotification(notif)

        val userName = prob?.userName ?: "গ্রাহক"
        val chatMessageContent = if (accept) {
            "✅ আমি ৳$formattedAmount অতিরিক্ত বিল অনুমোদন করেছি।"
        } else {
            "❌ আমি ৳$formattedAmount অতিরিক্ত বিলের অনুরোধ প্রত্যাখ্যান করেছি।"
        }

        sendMessage(
            problemId = charge.problemId,
            senderId = charge.userId,
            receiverId = charge.solverId,
            senderName = userName,
            content = chatMessageContent
        )
    }

    fun getPendingAdditionalCharges(problemId: String) = additionalChargeDao.getPendingByProblemId(problemId)

    fun getAllAdditionalCharges(problemId: String) = additionalChargeDao.getAllByProblemId(problemId)

    fun getRecentReputationEvents(userId: String, limit: Int = 20) = reputationEventDao.getRecentByUserId(userId, limit)
    fun getReputationHistory(userId: String) = reputationEventDao.getRecentByUserId(userId, 20)

    suspend fun clearAllDatabaseAndReset(context: android.content.Context? = null) {
        // Clear all Room tables
        db.clearAllTables()

        // Wipe Firestore collections & Storage
        FirebaseSyncManager.clearAllCloudData(context)

        // Re-seed default categories & base data
        db.seedInitialData()

        // Log critical audit entry
        try {
            logAdminAction(
                actionType = "FACTORY_RESET",
                targetId = "ALL_DATA",
                targetName = "SYSTEM",
                details = "অ্যাডমিন কর্তৃক সমস্ত ডেটাবেস এবং ক্লাউড Firestore ফ্যাক্টরি রিসেট করা হয়েছে।"
            )
        } catch (_: Exception) {}
    }

    private val DAILY_ACTIVITY_EVENT_TYPES = listOf("BID_WON", "PROBLEM_POSTED", "WITHDRAWAL_COMPLETED")
    private val DAILY_ACTIVITY_CAP = 2.0

    private suspend fun applyCappedActivityReputation(
        userId: String,
        eventType: String,
        scoreChange: Double,
        problemId: String?,
        note: String
    ) {
        val since = System.currentTimeMillis() - (24L * 60 * 60 * 1000)
        val todaysGain = reputationEventDao.getSumScoreChangeSince(userId, DAILY_ACTIVITY_EVENT_TYPES, since)
        if (todaysGain >= DAILY_ACTIVITY_CAP) return // আজকের ক্যাপ পূর্ণ, আর যোগ হবে না
        val allowedChange = scoreChange.coerceAtMost((DAILY_ACTIVITY_CAP - todaysGain).coerceAtLeast(0.0))
        if (allowedChange <= 0.0) return
        applyReputationChange(userId, eventType, allowedChange, problemId, note)
    }

    private suspend fun applyCappedPerProblemReputation(
        userId: String,
        eventType: String,
        rawChange: Double,
        problemId: String,
        note: String
    ) {
        val capSetting = platformSettingDao.getSetting("extra_bill_reputation_cap_per_problem")?.toDoubleOrNull() ?: 10.0
        val alreadyGained = reputationEventDao.getSumScoreChangeForProblem(
            userId,
            listOf("EXTRA_CHARGE_VIA_APP", "EXTRA_CHARGE_ACCEPTED"),
            problemId
        )
        val allowedChange = (capSetting - alreadyGained).coerceIn(0.0, rawChange.coerceAtLeast(0.0))
        if (allowedChange > 0.0) {
            applyReputationChange(userId, eventType, allowedChange, problemId, note)
        }
    }

    suspend fun applyReputationChange(
        userId: String,
        eventType: String,
        scoreChange: Double,
        problemId: String? = null,
        note: String
    ) {
        val user = userDao.getUserById(userId) ?: return
        val newScore = (user.reputationScore + scoreChange).coerceIn(0.0, 100.0)
        val updated = user.copy(reputationScore = newScore, updatedAt = System.currentTimeMillis())
        userDao.updateUser(updated)
        FirebaseSyncManager.syncUser(updated)

        val event = ReputationEventEntity(
            id = "REP_${UUID.randomUUID().toString().take(8)}",
            userId = userId,
            eventType = eventType,
            problemId = problemId,
            scoreChange = scoreChange,
            scoreAfter = newScore,
            note = note
        )
        reputationEventDao.insert(event)
        FirebaseSyncManager.syncReputationEvent(event)
    }

    suspend fun runMonthlyFreeQuotaReset() {
        val currentMonthKey = java.text.SimpleDateFormat("yyyy-MM", java.util.Locale.US).format(java.util.Date())
        val allUsers = userDao.getAllUsersOnce()
        allUsers.filter { it.freeJobsMonthKey.isNotEmpty() && it.freeJobsMonthKey != currentMonthKey }
            .forEach { user ->
                val updated = user.copy(freeJobsUsedThisMonth = 0, freeJobsMonthKey = currentMonthKey)
                userDao.updateUser(updated)
                FirebaseSyncManager.syncUser(updated)
            }
    }

    suspend fun runInactivityReputationDecay() {
        val now = System.currentTimeMillis()
        val sevenDaysMs = 7L * 24 * 60 * 60 * 1000
        val thirtyDaysMs = 30L * 24 * 60 * 60 * 1000
        val allUsers = userDao.getAllUsersList()
        for (user in allUsers) {
            val inactiveDuration = now - user.updatedAt
            val alreadyChecked = now - user.lastReputationDecayCheckAt
            if (alreadyChecked < sevenDaysMs) continue // একই সপ্তাহে দুইবার চেক না করার জন্য

            if (inactiveDuration >= thirtyDaysMs) {
                applyReputationChange(user.id, "INACTIVE_30_DAYS", -5.0, null, "৩০ দিন নিষ্ক্রিয় থাকার কারণে রেপুটেশন হ্রাস")
            } else if (inactiveDuration >= sevenDaysMs) {
                applyReputationChange(user.id, "INACTIVE_7_DAYS", -2.0, null, "৭ দিন নিষ্ক্রিয় থাকার কারণে রেপুটেশন হ্রাস")
            }
            val updatedUser = userDao.getUserById(user.id)
            if (updatedUser != null) {
                val decayCheckedUser = updatedUser.copy(lastReputationDecayCheckAt = now)
                userDao.updateUser(decayCheckedUser)
                FirebaseSyncManager.syncUser(decayCheckedUser)
            }
        }
    }

    suspend fun reportAbuse(
        reporterId: String,
        reportedUserId: String,
        reason: String,
        details: String = "",
        contextType: String? = null,
        relatedProblemId: String? = null
    ) {
        val reportedUser = userDao.getUserById(reportedUserId)
        val reporterUser = userDao.getUserById(reporterId)
        val ctx = if (!contextType.isNullOrBlank()) " [উৎস: $contextType]" else ""
        val det = if (details.isNotBlank()) ", বিবরণ: $details" else ""
        val prob = if (!relatedProblemId.isNullOrBlank()) ", সম্পর্কিত সমস্যা: $relatedProblemId" else ""
        logAdminAction(
            actionType = "USER_REPORT",
            targetId = reportedUserId,
            targetName = reportedUser?.name ?: reportedUserId,
            details = "অভিযোগকারী: ${reporterUser?.name ?: reporterId} ($reporterId), কারণ: $reason$det$ctx$prob"
        )
    }

    suspend fun adminUpdateDirectContractStatus(problemId: String, status: String, directContractStatus: String) {
        val problem = problemDao.getProblemById(problemId) ?: return

        if (status == "COMPLETED" && problem.status != "COMPLETED") {
            // Automatically complete problem and credit solver wallet balance via escrow release
            confirmReleaseAndComplete(problem, includeExtraAmount = false)
            val completedProblem = problemDao.getProblemById(problemId) ?: problem
            val updated = completedProblem.copy(
                directContractStatus = directContractStatus,
                lastActivityAt = System.currentTimeMillis()
            )
            problemDao.updateProblem(updated)
            FirebaseSyncManager.syncProblem(updated)
        } else if (status == "CANCELLED" && problem.status != "CANCELLED") {
            adminCancelAndRefundDirectContract(problemId, "অ্যাডমিন কর্তৃক স্ট্যাটাস বাতিল করা হয়েছে")
            return
        } else {
            val updated = problem.copy(
                status = status,
                directContractStatus = directContractStatus,
                lastActivityAt = System.currentTimeMillis()
            )
            problemDao.updateProblem(updated)
            FirebaseSyncManager.syncProblem(updated)
        }

        val notifClient = NotificationEntity(
            id = "NOTIF_${UUID.randomUUID().toString().take(8)}",
            userId = problem.userId,
            title = "ডাইরেক্ট চুক্তি স্ট্যাটাস আপডেট",
            message = "\"${problem.title}\" ডাইরেক্ট চুক্তির স্ট্যাটাস পরিবর্তন করে '$status' করা হয়েছে।",
            targetType = "problem",
            targetId = problem.id,
            relatedProblemId = problem.id
        )
        notificationDao.insertNotification(notifClient)
        FirebaseSyncManager.syncNotification(notifClient)

        if (!problem.acceptedSolverId.isNullOrBlank()) {
            val notifSolver = NotificationEntity(
                id = "NOTIF_${UUID.randomUUID().toString().take(8)}",
                userId = problem.acceptedSolverId,
                title = "ডাইরেক্ট চুক্তি স্ট্যাটাস আপডেট",
                message = "\"${problem.title}\" ডাইরেক্ট চুক্তির স্ট্যাটাস পরিবর্তন করে '$status' করা হয়েছে।",
                targetType = "problem",
                targetId = problem.id,
                relatedProblemId = problem.id
            )
            notificationDao.insertNotification(notifSolver)
            FirebaseSyncManager.syncNotification(notifSolver)
        }

        logAdminAction(
            actionType = "UPDATE_DIRECT_CONTRACT_STATUS",
            targetId = problemId,
            targetName = problem.title,
            details = "নতুন সমস্যা স্ট্যাটাস: $status, চুক্তি স্ট্যাটাস: $directContractStatus"
        )
    }

    suspend fun adminCancelAndRefundDirectContract(problemId: String, reason: String) {
        val problem = problemDao.getProblemById(problemId) ?: return
        val updated = problem.copy(
            status = "CANCELLED",
            directContractStatus = "DECLINED",
            lastActivityAt = System.currentTimeMillis()
        )
        problemDao.updateProblem(updated)
        FirebaseSyncManager.syncProblem(updated)

        // If escrow was held for this problem, refund it
        val escrow = escrowDao.getByProblemId(problemId)
        if (escrow != null && escrow.status == "HELD") {
            adminRefundEscrow(escrow)
        }

        val notifClient = NotificationEntity(
            id = "NOTIF_${UUID.randomUUID().toString().take(8)}",
            userId = problem.userId,
            title = "ডাইরেক্ট চুক্তি বাতিল ও রিফান্ড",
            message = "\"${problem.title}\" চুক্তিটি অ্যাডমিন কর্তৃক বাতিল করা হয়েছে। কারণ: $reason",
            targetType = "problem",
            targetId = problem.id,
            relatedProblemId = problem.id
        )
        notificationDao.insertNotification(notifClient)
        FirebaseSyncManager.syncNotification(notifClient)

        if (!problem.acceptedSolverId.isNullOrBlank()) {
            val notifSolver = NotificationEntity(
                id = "NOTIF_${UUID.randomUUID().toString().take(8)}",
                userId = problem.acceptedSolverId,
                title = "ডাইরেক্ট চুক্তি বাতিল",
                message = "\"${problem.title}\" চুক্তিটি অ্যাডমিন কর্তৃক বাতিল করা হয়েছে। কারণ: $reason",
                targetType = "problem",
                targetId = problem.id,
                relatedProblemId = problem.id
            )
            notificationDao.insertNotification(notifSolver)
            FirebaseSyncManager.syncNotification(notifSolver)
        }

        // Post chat message notice
        sendMessage(
            problemId = problemId,
            senderId = "ADMIN",
            receiverId = problem.userId,
            senderName = "অ্যাডমিন সিদ্ধান্ত 🛡️",
            content = "⚠️ অ্যাডমিন কর্তৃক সরাসরি চুক্তিটি বাতিল ও রিফান্ড করা হয়েছে। কারণ: $reason"
        )

        logAdminAction(
            actionType = "CANCEL_DIRECT_CONTRACT",
            targetId = problemId,
            targetName = problem.title,
            details = "চুক্তি বাতিল ও রিফান্ড। কারণ: $reason"
        )
    }

    suspend fun adminEscalateDirectContract(problemId: String, note: String) {
        val problem = problemDao.getProblemById(problemId) ?: return
        logAdminAction(
            actionType = "ESCALATE_DIRECT_CONTRACT",
            targetId = problemId,
            targetName = problem.title,
            details = "অ্যাডমিন তদন্ত ও এসকেলেশন নোট: $note"
        )
    }
}


