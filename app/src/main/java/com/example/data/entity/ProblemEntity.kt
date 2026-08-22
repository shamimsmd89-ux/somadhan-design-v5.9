package com.example.data.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "problems")
data class ProblemEntity(
    @PrimaryKey val id: String,
    val userId: String,
    val userName: String,
    val userPhone: String,
    val userAddress: String,
    val title: String,
    val description: String,
    val categoryId: String,
    val categoryName: String,
    val isPhysical: Boolean,
    val latitude: Double,
    val longitude: Double,
    val minBudget: Double,
    val maxBudget: Double,
    val urgency: String, // "সাধারণ", "জরুরি", "খুব জরুরি"
    val status: String = "OPEN", // "OPEN", "IN_PROGRESS", "COMPLETED", "CANCELLED"
    val bidsCount: Int = 0,
    val acceptedBidId: String? = null,
    val acceptedSolverId: String? = null,
    val acceptedSolverName: String? = null,
    val acceptedAmount: Double? = null,
    val hasReleaseRequest: Boolean = false,
    val releaseRequestExtraAmount: Double = 0.0,
    val releaseRequestNote: String = "",
    val releaseRequestedAt: Long? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val completedAt: Long? = null,
    val isDirectContract: Boolean = false,
    val isPublic: Boolean = true,
    val directContractStatus: String? = null, // "PENDING_ACCEPTANCE", "ACCEPTED", "DECLINED"
    val deadline: String = "",
    val isDisputed: Boolean = false,
    val disputeReason: String? = null,
    val disputeInitiatorId: String? = null,
    val disputeInitiatorRole: String? = null, // "USER"
    val disputedAt: Long? = null,
    val isAdminInvolvedInChat: Boolean = false,
    val adminAssistanceRequestedBy: String? = null, // "USER", "SOLVER"
    val adminAssistanceRequestedAt: Long? = null,
    val isUserDeleted: Boolean = false,
    val appliedCommissionRate: Double? = null,
    val lastActivityAt: Long? = null,
    val solverLastSeenAt: Long? = null,
    val userLastSeenAt: Long? = null
)
