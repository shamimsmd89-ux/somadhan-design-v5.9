package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Assignment
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.Category
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Handshake
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.MonetizationOn
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Divider
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.data.entity.MessageEntity
import com.example.data.entity.ProblemEntity
import com.example.data.entity.UserEntity
import com.example.ui.theme.SomadhanBg
import com.example.ui.theme.SomadhanBorder
import com.example.ui.theme.SomadhanCardBg
import com.example.ui.theme.SomadhanDivider
import com.example.ui.theme.SomadhanError
import com.example.ui.theme.SomadhanErrorLight
import com.example.ui.theme.SomadhanInfo
import com.example.ui.theme.SomadhanOrange
import com.example.ui.theme.SomadhanOrangeLight
import com.example.ui.theme.SomadhanSuccess
import com.example.ui.theme.SomadhanSuccessLight
import com.example.ui.theme.SomadhanTextHint
import com.example.ui.theme.SomadhanTextPrimary
import com.example.ui.theme.SomadhanTextSecondary
import com.example.ui.viewmodel.SomadhanViewModel
import com.example.util.DistanceUtil
import com.example.util.Formatters

@Composable
fun AdminDirectContractsView(
    problems: List<ProblemEntity>,
    allUsers: List<UserEntity>,
    viewModel: SomadhanViewModel
) {
    val conversations by viewModel.userConversations.collectAsStateWithLifecycle()
    val heldEscrows by viewModel.allHeldEscrows.collectAsStateWithLifecycle()

    var searchQuery by remember { mutableStateOf("") }
    var selectedStatusFilter by remember { mutableStateOf("ALL") }

    // Dialog States
    var selectedChatProblemId by remember { mutableStateOf<String?>(null) }
    var contractForStatusChange by remember { mutableStateOf<ProblemEntity?>(null) }
    var contractForRefund by remember { mutableStateOf<ProblemEntity?>(null) }
    var refundReason by remember { mutableStateOf("") }
    var contractForEscalate by remember { mutableStateOf<ProblemEntity?>(null) }
    var escalateNote by remember { mutableStateOf("") }
    var contractForDelete by remember { mutableStateOf<ProblemEntity?>(null) }

    val directContracts = remember(problems) {
        problems.filter { it.isDirectContract }
    }

    val filteredContracts = remember(directContracts, searchQuery, selectedStatusFilter, allUsers) {
        directContracts.filter { contract ->
            val client = allUsers.find { it.id == contract.userId }
            val solver = allUsers.find { it.id == contract.acceptedSolverId }

            val matchesSearch = if (searchQuery.isBlank()) true else {
                val q = searchQuery.trim().lowercase()
                contract.title.lowercase().contains(q) ||
                        contract.userName.lowercase().contains(q) ||
                        (contract.acceptedSolverName?.lowercase()?.contains(q) == true) ||
                        (client?.phone?.contains(q) == true) ||
                        (solver?.phone?.contains(q) == true) ||
                        contract.categoryName.lowercase().contains(q) ||
                        contract.id.lowercase().contains(q)
            }

            val matchesStatus = when (selectedStatusFilter) {
                "PENDING" -> contract.directContractStatus == "PENDING_ACCEPTANCE"
                "IN_PROGRESS" -> contract.directContractStatus == "ACCEPTED" && contract.status != "COMPLETED" && contract.status != "CANCELLED"
                "COMPLETED" -> contract.status == "COMPLETED"
                "CANCELLED" -> contract.status == "CANCELLED" || contract.directContractStatus == "DECLINED"
                else -> true
            }

            matchesSearch && matchesStatus
        }
    }

    val pendingCount = directContracts.count { it.directContractStatus == "PENDING_ACCEPTANCE" }
    val inProgressCount = directContracts.count { it.directContractStatus == "ACCEPTED" && it.status != "COMPLETED" && it.status != "CANCELLED" }
    val completedCount = directContracts.count { it.status == "COMPLETED" }
    val cancelledCount = directContracts.count { it.status == "CANCELLED" || it.directContractStatus == "DECLINED" }
    val totalVolume = directContracts.filter { it.status == "COMPLETED" }.sumOf { it.acceptedAmount ?: it.minBudget }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp)
    ) {
        // Header Title
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = "🤝 সরাসরি চুক্তি (Direct-Assign) প্রজেক্ট",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = SomadhanTextPrimary
                )
                Text(
                    text = "P2P সরাসরি বরাদ্দকৃত কাজের পূর্ণ পর্যবেক্ষণ ও নিয়ন্ত্রণ",
                    fontSize = 12.sp,
                    color = SomadhanTextSecondary
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        // Summary Metric Cards
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(SomadhanCardBg)
                    .border(1.dp, SomadhanDivider, RoundedCornerShape(10.dp))
                    .padding(10.dp)
            ) {
                Column {
                    Text(text = "মোট চুক্তি", fontSize = 11.sp, color = SomadhanTextSecondary)
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "${DistanceUtil.toBengaliDigits(directContracts.size.toString())}টি",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = SomadhanOrange
                    )
                }
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(SomadhanCardBg)
                    .border(1.dp, SomadhanDivider, RoundedCornerShape(10.dp))
                    .padding(10.dp)
            ) {
                Column {
                    Text(text = "চলমান চুক্তি", fontSize = 11.sp, color = SomadhanTextSecondary)
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "${DistanceUtil.toBengaliDigits(inProgressCount.toString())}টি",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFF2563EB)
                    )
                }
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(SomadhanCardBg)
                    .border(1.dp, SomadhanDivider, RoundedCornerShape(10.dp))
                    .padding(10.dp)
            ) {
                Column {
                    Text(text = "সম্পন্ন ভলিউম", fontSize = 11.sp, color = SomadhanTextSecondary)
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "৳${DistanceUtil.toBengaliDigits(totalVolume.toInt().toString())}",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = SomadhanSuccess
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        // Search Bar
        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            placeholder = { Text("প্রজেক্টের নাম, ক্লায়েন্ট বা সলভার খুঁজুন...", fontSize = 12.sp) },
            leadingIcon = {
                Icon(imageVector = Icons.Default.Search, contentDescription = null, tint = SomadhanTextHint, modifier = Modifier.size(18.dp))
            },
            trailingIcon = {
                if (searchQuery.isNotEmpty()) {
                    IconButton(onClick = { searchQuery = "" }) {
                        Icon(imageVector = Icons.Default.Close, contentDescription = "Clear", tint = SomadhanTextHint, modifier = Modifier.size(16.dp))
                    }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(10.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = SomadhanOrange,
                unfocusedBorderColor = SomadhanBorder,
                focusedContainerColor = SomadhanCardBg,
                unfocusedContainerColor = SomadhanCardBg
            ),
            modifier = Modifier.fillMaxWidth()
        )

        Spacer(modifier = Modifier.height(8.dp))

        // Status Filter Chips
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            FilterChip(
                selected = selectedStatusFilter == "ALL",
                onClick = { selectedStatusFilter = "ALL" },
                label = { Text("সব (${directContracts.size})", fontSize = 11.sp) },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = SomadhanOrange,
                    selectedLabelColor = Color.White
                )
            )
            FilterChip(
                selected = selectedStatusFilter == "PENDING",
                onClick = { selectedStatusFilter = "PENDING" },
                label = { Text("অপেক্ষারত ($pendingCount)", fontSize = 11.sp) },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = SomadhanOrange,
                    selectedLabelColor = Color.White
                )
            )
            FilterChip(
                selected = selectedStatusFilter == "IN_PROGRESS",
                onClick = { selectedStatusFilter = "IN_PROGRESS" },
                label = { Text("চলমান ($inProgressCount)", fontSize = 11.sp) },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = SomadhanOrange,
                    selectedLabelColor = Color.White
                )
            )
            FilterChip(
                selected = selectedStatusFilter == "COMPLETED",
                onClick = { selectedStatusFilter = "COMPLETED" },
                label = { Text("সম্পন্ন ($completedCount)", fontSize = 11.sp) },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = SomadhanOrange,
                    selectedLabelColor = Color.White
                )
            )
            FilterChip(
                selected = selectedStatusFilter == "CANCELLED",
                onClick = { selectedStatusFilter = "CANCELLED" },
                label = { Text("বাতিল ($cancelledCount)", fontSize = 11.sp) },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = SomadhanOrange,
                    selectedLabelColor = Color.White
                )
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        if (filteredContracts.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (searchQuery.isNotBlank()) "কোনো ফলাফল পাওয়া যায়নি" else "কোনো সরাসরি চুক্তি পাওয়া যায়নি",
                    fontSize = 14.sp,
                    color = SomadhanTextHint
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(filteredContracts, key = { it.id }) { contract ->
                    val client = allUsers.find { it.id == contract.userId }
                    val solver = allUsers.find { it.id == contract.acceptedSolverId }
                    val hasEscrow = heldEscrows.any { it.problemId == contract.id }
                    val amount = contract.acceptedAmount ?: contract.minBudget

                    Card(
                        colors = CardDefaults.cardColors(containerColor = SomadhanCardBg),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, SomadhanDivider, RoundedCornerShape(12.dp))
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            // Top Row: Title & Status Badge
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = contract.title,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 15.sp,
                                        color = SomadhanTextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(
                                        text = "আইডি: ${contract.id} • ক্যাটাগরি: ${contract.categoryName}",
                                        fontSize = 11.sp,
                                        color = SomadhanTextHint
                                    )
                                }
                                Spacer(modifier = Modifier.width(6.dp))

                                // Status Badge
                                val (statusBg, statusFg, statusText) = when {
                                    contract.status == "COMPLETED" -> Triple(SomadhanSuccessLight, SomadhanSuccess, "সম্পন্ন")
                                    contract.status == "CANCELLED" || contract.directContractStatus == "DECLINED" -> Triple(SomadhanErrorLight, SomadhanError, "বাতিলকৃত")
                                    contract.directContractStatus == "ACCEPTED" -> Triple(Color(0xFFDBEAFE), Color(0xFF1E40AF), "গৃহীত ও চলমান")
                                    else -> Triple(SomadhanOrangeLight, SomadhanOrange, "অপেক্ষারত")
                                }

                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(statusBg)
                                        .padding(horizontal = 8.dp, vertical = 4.dp)
                                    ) {
                                    Text(
                                        text = statusText,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = statusFg
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.height(10.dp))

                            // Parties: Client <-> Solver
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(SomadhanBg)
                                    .padding(10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                // Client Info
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "ক্লায়েন্ট (গ্রাহক):",
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = SomadhanTextHint
                                    )
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(
                                        text = client?.name ?: contract.userName,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = SomadhanTextPrimary
                                    )
                                    if (!client?.phone.isNullOrBlank()) {
                                        Text(
                                            text = client?.phone ?: "",
                                            fontSize = 11.sp,
                                            color = SomadhanTextSecondary
                                        )
                                    }
                                }

                                Spacer(modifier = Modifier.width(8.dp))

                                // Solver Info
                                Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                                    Text(
                                        text = "মনোনীত সমাধানকারী:",
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = SomadhanTextHint
                                    )
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(
                                        text = solver?.name ?: contract.acceptedSolverName ?: "অনির্ধারিত",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = SomadhanOrange
                                    )
                                    if (!solver?.phone.isNullOrBlank()) {
                                        Text(
                                            text = solver?.phone ?: "",
                                            fontSize = 11.sp,
                                            color = SomadhanTextSecondary
                                        )
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(8.dp))

                            // Financials, Duration & Escrow Status
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = Icons.Default.MonetizationOn,
                                        contentDescription = null,
                                        tint = SomadhanSuccess,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = "বাজেট: ৳${DistanceUtil.toBengaliDigits(amount.toInt().toString())}",
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = SomadhanSuccess
                                    )
                                }

                                if (contract.deadline.isNotBlank()) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(
                                            imageVector = Icons.Default.Schedule,
                                            contentDescription = null,
                                            tint = SomadhanTextSecondary,
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(
                                            text = "সময়: ${contract.deadline}",
                                            fontSize = 11.sp,
                                            color = SomadhanTextSecondary
                                        )
                                    }
                                }

                                if (hasEscrow) {
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(SomadhanSuccessLight)
                                            .padding(horizontal = 6.dp, vertical = 2.dp)
                                    ) {
                                        Text(
                                            text = "🛡️ Escrow সুরক্ষিত",
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = SomadhanSuccess
                                        )
                                    }
                                }
                            }

                            if (contract.description.isNotBlank()) {
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    text = "বিবরণ: ${contract.description}",
                                    fontSize = 12.sp,
                                    color = SomadhanTextSecondary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            Spacer(modifier = Modifier.height(10.dp))
                            Divider(color = SomadhanDivider, thickness = 0.5.dp)
                            Spacer(modifier = Modifier.height(8.dp))

                            // Action Button Bar
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "তৈরি: ${Formatters.formatTimeAgo(contract.createdAt)}",
                                    fontSize = 10.sp,
                                    color = SomadhanTextHint
                                )

                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    // Chat Monitor Button
                                    OutlinedButton(
                                        onClick = { selectedChatProblemId = contract.id },
                                        shape = RoundedCornerShape(6.dp),
                                        colors = ButtonDefaults.outlinedButtonColors(contentColor = SomadhanOrange),
                                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                        modifier = Modifier.height(30.dp)
                                    ) {
                                        Icon(Icons.Default.Chat, contentDescription = null, modifier = Modifier.size(13.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("চ্যাট মনিটর", fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                    }

                                    // Change Status Button
                                    OutlinedButton(
                                        onClick = { contractForStatusChange = contract },
                                        shape = RoundedCornerShape(6.dp),
                                        colors = ButtonDefaults.outlinedButtonColors(contentColor = SomadhanTextPrimary),
                                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                        modifier = Modifier.height(30.dp)
                                    ) {
                                        Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(13.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("স্ট্যাটাস", fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                    }

                                    // Complete & Release Payment to Solver Wallet
                                    if (contract.status != "CANCELLED" && contract.status != "COMPLETED") {
                                        Button(
                                            onClick = {
                                                viewModel.adminUpdateDirectContractStatus(
                                                    contract.id,
                                                    "COMPLETED",
                                                    "COMPLETED"
                                                )
                                            },
                                            shape = RoundedCornerShape(6.dp),
                                            colors = ButtonDefaults.buttonColors(
                                                containerColor = SomadhanSuccessLight,
                                                contentColor = SomadhanSuccess
                                            ),
                                            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                            modifier = Modifier.height(30.dp)
                                        ) {
                                            Text("রিলিজ/সম্পন্ন", fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                        }
                                    }

                                    // Cancel & Refund
                                    if (contract.status != "CANCELLED" && contract.status != "COMPLETED") {
                                        Button(
                                            onClick = {
                                                contractForRefund = contract
                                                refundReason = ""
                                            },
                                            shape = RoundedCornerShape(6.dp),
                                            colors = ButtonDefaults.buttonColors(
                                                containerColor = SomadhanErrorLight,
                                                contentColor = SomadhanError
                                            ),
                                            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                            modifier = Modifier.height(30.dp)
                                        ) {
                                            Text("বাতিল/রিফান্ড", fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                        }
                                    }

                                    // Delete problem
                                    IconButton(
                                        onClick = { contractForDelete = contract },
                                        modifier = Modifier.size(30.dp)
                                    ) {
                                        Icon(Icons.Default.Delete, contentDescription = "মুছে ফেলুন", tint = SomadhanError, modifier = Modifier.size(16.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Modal Dialog: Chat Monitor
    selectedChatProblemId?.let { problemId ->
        val msgs = conversations.filter { it.problemId == problemId }
        val problem = problems.find { it.id == problemId }

        Dialog(onDismissRequest = { selectedChatProblemId = null }) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(550.dp)
                    .clip(RoundedCornerShape(16.dp)),
                color = SomadhanBg
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(16.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "💬 চুক্তি চ্যাট কথোপকথন",
                                fontWeight = FontWeight.Bold,
                                fontSize = 15.sp,
                                color = SomadhanTextPrimary
                            )
                            Text(
                                text = "${problem?.userName ?: "ক্লায়েন্ট"} ↔ ${problem?.acceptedSolverName ?: "সমাধানকারী"} (${msgs.size} টি বার্তা)",
                                fontSize = 11.sp,
                                color = SomadhanTextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(onClick = { selectedChatProblemId = null }) {
                            Icon(imageVector = Icons.Default.Close, contentDescription = "বন্ধ করুন")
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))
                    Divider(color = SomadhanDivider, thickness = 0.5.dp)
                    Spacer(modifier = Modifier.height(8.dp))

                    if (msgs.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("এই চুক্তির কোনো চ্যাট বার্তা পাওয়া যায়নি", fontSize = 13.sp, color = SomadhanTextHint)
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(msgs, key = { it.id }) { msg ->
                                Card(
                                    colors = CardDefaults.cardColors(containerColor = SomadhanCardBg),
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .border(1.dp, SomadhanDivider, RoundedCornerShape(10.dp))
                                ) {
                                    Column(modifier = Modifier.padding(10.dp)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = msg.senderName,
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = SomadhanOrange
                                            )
                                            Text(
                                                text = Formatters.formatTimeAgo(msg.timestamp),
                                                fontSize = 9.sp,
                                                color = SomadhanTextHint
                                            )
                                        }

                                        Spacer(modifier = Modifier.height(4.dp))

                                        Text(
                                            text = msg.content,
                                            fontSize = 12.sp,
                                            color = SomadhanTextPrimary
                                        )

                                        if (!msg.fileUrl.isNullOrBlank()) {
                                            Spacer(modifier = Modifier.height(4.dp))
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Icon(Icons.Default.AttachFile, contentDescription = null, tint = SomadhanOrange, modifier = Modifier.size(12.dp))
                                                Spacer(modifier = Modifier.width(4.dp))
                                                Text(
                                                    text = msg.fileName ?: "সংযুক্ত ফাইল",
                                                    fontSize = 10.sp,
                                                    color = SomadhanOrange,
                                                    fontWeight = FontWeight.SemiBold
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Modal Dialog: Change Status
    contractForStatusChange?.let { contract ->
        var selectedStatus by remember { mutableStateOf(contract.status) }

        AlertDialog(
            onDismissRequest = { contractForStatusChange = null },
            title = { Text("চুক্তির স্ট্যাটাস পরিবর্তন", fontWeight = FontWeight.Bold, fontSize = 15.sp) },
            text = {
                Column {
                    Text("বর্তমান স্ট্যাটাস: ${contract.status}", fontSize = 12.sp, color = SomadhanTextSecondary)
                    Spacer(modifier = Modifier.height(10.dp))

                    val statuses = listOf("IN_PROGRESS" to "গৃহীত ও চলমান (IN_PROGRESS)", "COMPLETED" to "সম্পন্ন (COMPLETED)", "CANCELLED" to "বাতিলকৃত (CANCELLED)")
                    statuses.forEach { (statKey, statLabel) ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(6.dp))
                                .clickable { selectedStatus = statKey }
                                .padding(vertical = 6.dp)
                        ) {
                            androidx.compose.material3.RadioButton(
                                selected = selectedStatus == statKey,
                                onClick = { selectedStatus = statKey }
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(text = statLabel, fontSize = 12.sp, color = SomadhanTextPrimary)
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val directStatus = if (selectedStatus == "COMPLETED" || selectedStatus == "IN_PROGRESS") "ACCEPTED" else "DECLINED"
                        viewModel.adminUpdateDirectContractStatus(
                            problemId = contract.id,
                            status = selectedStatus,
                            directContractStatus = directStatus
                        )
                        contractForStatusChange = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = SomadhanOrange)
                ) {
                    Text("সংরক্ষণ করুন", color = Color.White)
                }
            },
            dismissButton = {
                TextButton(onClick = { contractForStatusChange = null }) {
                    Text("বাতিল")
                }
            }
        )
    }

    // Modal Dialog: Cancel & Refund
    contractForRefund?.let { contract ->
        AlertDialog(
            onDismissRequest = { contractForRefund = null },
            title = { Text("ডাইরেক্ট চুক্তি বাতিল ও রিফান্ড", fontWeight = FontWeight.Bold, fontSize = 15.sp) },
            text = {
                Column {
                    Text("আপনি কি \"${contract.title}\" চুক্তিটি বাতিল এবং ক্লায়েন্টকে রিফান্ড করতে চান?", fontSize = 12.sp, color = SomadhanTextSecondary)
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedTextField(
                        value = refundReason,
                        onValueChange = { refundReason = it },
                        placeholder = { Text("বাতিল ও রিফান্ডের কারণ লিখুন...", fontSize = 11.sp) },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.adminCancelAndRefundDirectContract(
                            problemId = contract.id,
                            reason = refundReason.ifBlank { "অ্যাডমিন কর্তৃক চুক্তি বাতিল" }
                        )
                        contractForRefund = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = SomadhanError)
                ) {
                    Text("বাতিল ও রিফান্ড করুন", color = Color.White)
                }
            },
            dismissButton = {
                TextButton(onClick = { contractForRefund = null }) {
                    Text("না")
                }
            }
        )
    }

    // Modal Dialog: Delete Problem
    contractForDelete?.let { contract ->
        AlertDialog(
            onDismissRequest = { contractForDelete = null },
            title = { Text("ডাইরেক্ট প্রজেক্ট মুছবেন?", fontWeight = FontWeight.Bold, fontSize = 15.sp) },
            text = {
                Text("এটি স্থায়ীভাবে ডাটাবেস ও ক্লাউড থেকে মুছে যাবে।", fontSize = 12.sp, color = SomadhanTextSecondary)
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.adminDeleteProblem(contract.id)
                        contractForDelete = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = SomadhanError)
                ) {
                    Text("স্থায়ীভাবে মুছুন", color = Color.White)
                }
            },
            dismissButton = {
                TextButton(onClick = { contractForDelete = null }) {
                    Text("বাতিল")
                }
            }
        )
    }
}
