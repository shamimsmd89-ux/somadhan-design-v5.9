package com.example.ui.screens

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Gavel
import androidx.compose.material.icons.filled.Handshake
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.SomadhanError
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
import com.example.ui.theme.SomadhanSuccess
import com.example.ui.theme.SomadhanOrange
import com.example.ui.theme.SomadhanTextHint
import com.example.ui.theme.SomadhanTextPrimary
import com.example.ui.theme.SomadhanTextSecondary
import com.example.ui.viewmodel.SomadhanViewModel
import com.example.util.DistanceUtil
import com.example.util.FileAttachmentUtil
import com.example.util.Formatters

@Composable
fun AdminChatMonitoringView(
    viewModel: SomadhanViewModel,
    allProblems: List<ProblemEntity>,
    allUsers: List<UserEntity>
) {
    val context = LocalContext.current
    val conversations by viewModel.userConversations.collectAsStateWithLifecycle()

    var searchQuery by remember { mutableStateOf("") }
    var selectedFilter by remember { mutableStateOf("ALL") } // ALL, DISPUTES, ATTACHMENTS, PROPOSALS
    var selectedThreadProblemId by remember { mutableStateOf<String?>(null) }
    var messageToDelete by remember { mutableStateOf<MessageEntity?>(null) }
    var adminMessageText by remember { mutableStateOf("") }

    val threads = remember(conversations) {
        conversations.groupBy { it.problemId }
    }

    val filteredProblemIds = remember(threads, searchQuery, selectedFilter, allProblems) {
        threads.keys.filter { problemId ->
            val msgs = threads[problemId] ?: emptyList()
            val problem = allProblems.find { it.id == problemId }

            val matchesSearch = if (searchQuery.isBlank()) true else {
                val titleMatch = problem?.title?.contains(searchQuery, ignoreCase = true) == true
                val msgMatch = msgs.any { it.content.contains(searchQuery, ignoreCase = true) || it.senderName.contains(searchQuery, ignoreCase = true) }
                titleMatch || msgMatch
            }

            val matchesFilter = when (selectedFilter) {
                "DISPUTES" -> problem?.isDisputed == true || msgs.any { it.isDisputeNotice }
                "ATTACHMENTS" -> msgs.any { !it.fileUrl.isNullOrBlank() }
                "PROPOSALS" -> msgs.any { it.isDirectContractProposal }
                else -> true
            }

            matchesSearch && matchesFilter
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp)
    ) {
        Text(
            text = "💬 চ্যাট ও মেসেজ মনিটরিং",
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold,
            color = SomadhanTextPrimary
        )
        Text(
            text = "মোট থ্রেড: ${DistanceUtil.toBengaliDigits(threads.size.toString())} টি | মোট বার্তা: ${DistanceUtil.toBengaliDigits(conversations.size.toString())} টি",
            fontSize = 12.sp,
            color = SomadhanTextSecondary
        )

        Spacer(modifier = Modifier.height(12.dp))

        // Search Bar
        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            placeholder = { Text("ব্যবহারকারীর নাম বা সমস্যা খুঁজুন...", fontSize = 13.sp) },
            leadingIcon = {
                Icon(imageVector = Icons.Default.Search, contentDescription = null, tint = SomadhanTextHint)
            },
            singleLine = true,
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = SomadhanOrange,
                unfocusedBorderColor = SomadhanBorder,
                focusedContainerColor = SomadhanCardBg,
                unfocusedContainerColor = SomadhanCardBg
            ),
            modifier = Modifier.fillMaxWidth()
        )

        Spacer(modifier = Modifier.height(8.dp))

        // Filter chips
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(
                selected = selectedFilter == "ALL",
                onClick = { selectedFilter = "ALL" },
                label = { Text("সব (${threads.size})", fontSize = 11.5.sp) },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = SomadhanOrange,
                    selectedLabelColor = Color.White
                )
            )
            val disputeCount = threads.keys.count { pid -> allProblems.find { it.id == pid }?.isDisputed == true }
            FilterChip(
                selected = selectedFilter == "DISPUTES",
                onClick = { selectedFilter = "DISPUTES" },
                label = { Text("🚨 বিরোধ (${DistanceUtil.toBengaliDigits(disputeCount.toString())})", fontSize = 11.5.sp) },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = Color(0xFFDC2626),
                    selectedLabelColor = Color.White
                )
            )
            FilterChip(
                selected = selectedFilter == "ATTACHMENTS",
                onClick = { selectedFilter = "ATTACHMENTS" },
                label = { Text("ফাইলযুক্ত", fontSize = 11.5.sp) },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = SomadhanOrange,
                    selectedLabelColor = Color.White
                )
            )
            FilterChip(
                selected = selectedFilter == "PROPOSALS",
                onClick = { selectedFilter = "PROPOSALS" },
                label = { Text("প্রস্তাব", fontSize = 11.5.sp) },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = SomadhanOrange,
                    selectedLabelColor = Color.White
                )
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        if (filteredProblemIds.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "কোনো চ্যাট থ্রেড খুঁজে পাওয়া যায়নি",
                    fontSize = 14.sp,
                    color = SomadhanTextHint
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(filteredProblemIds) { problemId ->
                    val msgs = threads[problemId] ?: emptyList()
                    val latestMsg = msgs.maxByOrNull { it.timestamp }
                    val problem = allProblems.find { it.id == problemId }
                    val attachmentCount = msgs.count { !it.fileUrl.isNullOrBlank() }
                    val proposalCount = msgs.count { it.isDirectContractProposal }
                    val isDisputed = problem?.isDisputed == true

                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = if (isDisputed) Color(0xFFFEF2F2) else SomadhanCardBg
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(
                                width = if (isDisputed) 1.5.dp else 1.dp,
                                color = if (isDisputed) Color(0xFFEF4444) else SomadhanDivider,
                                shape = RoundedCornerShape(12.dp)
                            )
                            .clickable {
                                selectedThreadProblemId = problemId
                                val threadProblem = allProblems.find { it.id == problemId }
                                val pTitle = threadProblem?.title ?: "সমস্যা আইডি: $problemId"
                                val clientName = threadProblem?.userName ?: "অজানা"
                                val solverName = threadProblem?.acceptedSolverName ?: "অনির্ধারিত"
                                viewModel.adminLogChatView(
                                    problemId = problemId,
                                    problemTitle = pTitle,
                                    details = "অ্যাডমিন কর্তৃক চ্যাট থ্রেড পর্যবেক্ষণ (ক্লায়েন্ট: $clientName, সমাধানকারী: $solverName)"
                                )
                            }
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    modifier = Modifier.weight(1f),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = if (isDisputed) Icons.Default.Warning else Icons.Default.Chat,
                                        contentDescription = null,
                                        tint = if (isDisputed) Color(0xFFDC2626) else SomadhanOrange,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = problem?.title ?: "সমস্যার চ্যাট থ্রেড",
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 14.sp,
                                        color = if (isDisputed) Color(0xFF991B1B) else SomadhanTextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                if (latestMsg != null) {
                                    Text(
                                        text = Formatters.formatTimeAgo(latestMsg.timestamp),
                                        fontSize = 10.sp,
                                        color = SomadhanTextHint
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.height(6.dp))

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = "ক্লায়েন্ট: ${problem?.userName ?: "অজানা"}",
                                    fontSize = 11.sp,
                                    color = SomadhanTextSecondary
                                )
                                Text(text = "•", fontSize = 11.sp, color = SomadhanTextHint)
                                Text(
                                    text = "সমাধানকারী: ${problem?.acceptedSolverName ?: "অনির্ধারিত"}",
                                    fontSize = 11.sp,
                                    color = SomadhanOrange
                                )
                            }

                            Spacer(modifier = Modifier.height(6.dp))

                            Text(
                                text = latestMsg?.let { "${it.senderName}: ${it.content}" } ?: "কোনো বার্তা নেই",
                                fontSize = 12.sp,
                                color = SomadhanTextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )

                            Spacer(modifier = Modifier.height(8.dp))

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                if (isDisputed) {
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(Color(0xFFEF4444))
                                            .padding(horizontal = 6.dp, vertical = 2.dp)
                                    ) {
                                        Text(
                                            text = "🚨 বিরোধ চলছে",
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = Color.White
                                        )
                                    }
                                    if (problem?.isAdminInvolvedInChat == true) {
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(Color(0xFF4F46E5).copy(alpha = 0.15f))
                                                .padding(horizontal = 6.dp, vertical = 2.dp)
                                        ) {
                                            Text(
                                                text = "🛡️ অ্যাডমিন যুক্ত",
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = Color(0xFF4F46E5)
                                            )
                                        }
                                    }
                                }

                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(SomadhanBg)
                                        .padding(horizontal = 6.dp, vertical = 2.dp)
                                ) {
                                    Text(
                                        text = "মোট বার্তা: ${DistanceUtil.toBengaliDigits(msgs.size.toString())}",
                                        fontSize = 10.sp,
                                        color = SomadhanTextSecondary
                                    )
                                }
                                if (attachmentCount > 0) {
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(SomadhanOrange.copy(alpha = 0.12f))
                                            .padding(horizontal = 6.dp, vertical = 2.dp)
                                    ) {
                                        Text(
                                            text = "📎 ফাইল: ${DistanceUtil.toBengaliDigits(attachmentCount.toString())}",
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = SomadhanOrange
                                        )
                                    }
                                }
                                if (proposalCount > 0) {
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(SomadhanSuccess.copy(alpha = 0.12f))
                                            .padding(horizontal = 6.dp, vertical = 2.dp)
                                    ) {
                                        Text(
                                            text = "🎯 সরাসরি প্রস্তাব",
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = SomadhanSuccess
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

    // Modal to view messages inside thread
    selectedThreadProblemId?.let { problemId ->
        val msgs = threads[problemId] ?: emptyList()
        val problem = allProblems.find { it.id == problemId }

        Dialog(onDismissRequest = { selectedThreadProblemId = null }) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(600.dp)
                    .clip(RoundedCornerShape(16.dp)),
                color = SomadhanBg
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(14.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = problem?.title ?: "চ্যাট বার্তা লগ",
                                fontWeight = FontWeight.Bold,
                                fontSize = 15.sp,
                                color = SomadhanTextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${problem?.userName} ↔ ${problem?.acceptedSolverName ?: "সমাধানকারী"}",
                                fontSize = 11.sp,
                                color = SomadhanTextSecondary
                            )
                        }
                        IconButton(onClick = { selectedThreadProblemId = null }) {
                            Icon(imageVector = Icons.Default.Close, contentDescription = "বন্ধ করুন")
                        }
                    }

                    // If problem is in Dispute, show Admin Dispute Panel inside modal
                    if (problem?.isDisputed == true) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Card(
                            colors = CardDefaults.cardColors(containerColor = Color(0xFFFEF2F2)),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(1.dp, Color(0xFFEF4444), RoundedCornerShape(8.dp))
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Default.Warning, contentDescription = null, tint = Color(0xFFDC2626), modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("বিরোধ চলমান", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color(0xFFDC2626))
                                    }
                                    if (problem.isAdminInvolvedInChat) {
                                        Text("🛡️ চ্যাটে আপনি যুক্ত আছেন", fontSize = 10.5.sp, fontWeight = FontWeight.Bold, color = Color(0xFF4F46E5))
                                    } else {
                                        Button(
                                            onClick = {
                                                viewModel.requestAdminAssistance(problem)
                                                Toast.makeText(context, "আপনি মধ্যস্থতার জন্য চ্যাটে যুক্ত হয়েছেন।", Toast.LENGTH_SHORT).show()
                                            },
                                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF4F46E5)),
                                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                                            shape = RoundedCornerShape(4.dp),
                                            modifier = Modifier.height(26.dp)
                                        ) {
                                            Text("চ্যাটে যুক্ত হন", fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                }

                                if (problem.disputeReason.orEmpty().isNotBlank()) {
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = "কারণ: ${problem.disputeReason.orEmpty()}",
                                        fontSize = 11.sp,
                                        color = SomadhanTextPrimary
                                    )
                                }

                                Spacer(modifier = Modifier.height(8.dp))
                                Text("অ্যাডমিন নিষ্পত্তি সিদ্ধান্ত:", fontSize = 10.5.sp, fontWeight = FontWeight.Bold, color = SomadhanTextSecondary)
                                Spacer(modifier = Modifier.height(4.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Button(
                                        onClick = {
                                            viewModel.adminResolveDispute(
                                                problemId = problem.id,
                                                resolution = "RELEASE_TO_SOLVER",
                                                decisionNote = "অ্যাডমিন কর্তৃক বিরোধ সমাধান করে অর্থ সমাধানকারীকে রিলিজ করা হয়েছে।",
                                                onSuccess = {
                                                    Toast.makeText(context, "সমাধানকারীকে অর্থ রিলিজ সফল হয়েছে!", Toast.LENGTH_SHORT).show()
                                                }
                                            )
                                        },
                                        colors = ButtonDefaults.buttonColors(containerColor = SomadhanSuccess),
                                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp),
                                        shape = RoundedCornerShape(6.dp),
                                        modifier = Modifier.weight(1f).height(32.dp)
                                    ) {
                                        Text("রিলিজ দিন", fontSize = 10.5.sp, fontWeight = FontWeight.Bold)
                                    }
                                    Button(
                                        onClick = {
                                            viewModel.adminResolveDispute(
                                                problemId = problem.id,
                                                resolution = "REFUND_TO_USER",
                                                decisionNote = "অ্যাডমিন কর্তৃক বিরোধ পর্যালোচনা করে ক্লায়েন্টকে সম্পূর্ণ অর্থ রিফান্ড করা হয়েছে।",
                                                onSuccess = {
                                                    Toast.makeText(context, "ক্লায়েন্টকে সম্পূর্ণ রিফান্ড প্রদান করা হয়েছে!", Toast.LENGTH_SHORT).show()
                                                }
                                            )
                                        },
                                        colors = ButtonDefaults.buttonColors(containerColor = SomadhanError),
                                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp),
                                        shape = RoundedCornerShape(6.dp),
                                        modifier = Modifier.weight(1f).height(32.dp)
                                    ) {
                                        Text("রিফান্ড করুন", fontSize = 10.5.sp, fontWeight = FontWeight.Bold)
                                    }
                                    Button(
                                        onClick = {
                                            viewModel.adminResolveDispute(
                                                problemId = problem.id,
                                                resolution = "SPLIT_SETTLEMENT",
                                                decisionNote = "অ্যাডমিন কর্তৃক বিরোধ সমঝোতা করে ৫০-৫০ হারে রিলিজ ও রিফান্ড করা হয়েছে।",
                                                onSuccess = {
                                                    Toast.makeText(context, "৫০-৫০ সমঝোতা সফল হয়েছে!", Toast.LENGTH_SHORT).show()
                                                }
                                            )
                                        },
                                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFD97706)),
                                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp),
                                        shape = RoundedCornerShape(6.dp),
                                        modifier = Modifier.weight(1.1f).height(32.dp)
                                    ) {
                                        Text("৫০/৫০ সমঝোতা", fontSize = 10.5.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(msgs) { msg ->
                            Card(
                                colors = CardDefaults.cardColors(
                                    containerColor = if (msg.isAdminMessage) Color(0xFFEEF2FF) else if (msg.isDisputeNotice) Color(0xFFFEF3C7) else SomadhanCardBg
                                ),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .border(
                                        1.dp,
                                        if (msg.isAdminMessage) Color(0xFF4F46E5).copy(alpha = 0.3f) else SomadhanDivider,
                                        RoundedCornerShape(10.dp)
                                    )
                            ) {
                                Column(modifier = Modifier.padding(10.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            if (msg.isAdminMessage) {
                                                Icon(Icons.Default.Shield, contentDescription = null, tint = Color(0xFF4F46E5), modifier = Modifier.size(13.dp))
                                                Spacer(modifier = Modifier.width(4.dp))
                                            }
                                            Text(
                                                text = msg.senderName,
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = if (msg.isAdminMessage) Color(0xFF4F46E5) else SomadhanOrange
                                            )
                                        }
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text(
                                                text = Formatters.formatTimeAgo(msg.timestamp),
                                                fontSize = 9.sp,
                                                color = SomadhanTextHint
                                            )
                                            Spacer(modifier = Modifier.width(4.dp))
                                            IconButton(
                                                onClick = { messageToDelete = msg },
                                                modifier = Modifier.size(22.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.DeleteOutline,
                                                    contentDescription = "মেসেজ মুছুন",
                                                    tint = SomadhanError,
                                                    modifier = Modifier.size(15.dp)
                                                )
                                            }
                                        }
                                    }

                                    if (msg.isDirectContractProposal) {
                                        Spacer(modifier = Modifier.height(4.dp))
                                        Text(
                                            text = "🎯 সরাসরি চুক্তি প্রস্তাব (বাজেট: ৳${msg.directContractBudget ?: 0.0}, মেয়াদ: ${msg.directContractDuration ?: ""})",
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = SomadhanSuccess
                                        )
                                    }

                                    if (!msg.fileUrl.isNullOrBlank()) {
                                        Spacer(modifier = Modifier.height(4.dp))
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(SomadhanBg)
                                                .clickable {
                                                    FileAttachmentUtil.openFile(context, msg.fileUrl, msg.fileName)
                                                }
                                                .padding(6.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Description,
                                                contentDescription = null,
                                                tint = SomadhanOrange,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text(
                                                text = "সংযুক্ত: ${msg.fileName ?: "ফাইল খুলুন"}",
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.Medium,
                                                color = SomadhanOrange
                                            )
                                        }
                                    }

                                    if (msg.content.isNotBlank()) {
                                        Spacer(modifier = Modifier.height(4.dp))
                                        Text(
                                            text = msg.content,
                                            fontSize = 12.sp,
                                            color = SomadhanTextPrimary
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Admin Chat Message Intervention input
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = adminMessageText,
                            onValueChange = { adminMessageText = it },
                            placeholder = { Text("অ্যাডমিন বার্তা বা নির্দেশনা দিন...", fontSize = 12.sp) },
                            singleLine = true,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = Color(0xFF4F46E5),
                                unfocusedBorderColor = SomadhanBorder,
                                focusedContainerColor = SomadhanCardBg,
                                unfocusedContainerColor = SomadhanCardBg
                            ),
                            modifier = Modifier.weight(1f).height(48.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Button(
                            onClick = {
                                if (adminMessageText.isNotBlank()) {
                                    val text = adminMessageText.trim()
                                    adminMessageText = ""
                                    viewModel.adminSendMessageToProblemChat(problemId, text)
                                    Toast.makeText(context, "অ্যাডমিন বার্তা প্রেরণ করা হয়েছে।", Toast.LENGTH_SHORT).show()
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF4F46E5)),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.height(48.dp)
                        ) {
                            Icon(Icons.Default.Send, contentDescription = "পাঠান", tint = Color.White, modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }
        }
    }

    messageToDelete?.let { msg ->
        AlertDialog(
            onDismissRequest = { messageToDelete = null },
            title = {
                Text(
                    text = "মেসেজ মুছে ফেলার নিশ্চিতকরণ",
                    fontWeight = FontWeight.Bold,
                    color = SomadhanTextPrimary
                )
            },
            text = {
                Text(
                    text = "আপনি কি নিশ্চিতভাবে এই বার্তাটি মুছে ফেলতে চান?\n\n\"${msg.content.take(80)}\"",
                    color = SomadhanTextSecondary,
                    fontSize = 13.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val msgId = msg.id
                        messageToDelete = null
                        viewModel.adminDeleteMessage(msgId)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = SomadhanError)
                ) {
                    Text("মুছে ফেলুন", color = Color.White)
                }
            },
            dismissButton = {
                TextButton(onClick = { messageToDelete = null }) {
                    Text("বাতিল", color = SomadhanTextSecondary)
                }
            }
        )
    }
}
