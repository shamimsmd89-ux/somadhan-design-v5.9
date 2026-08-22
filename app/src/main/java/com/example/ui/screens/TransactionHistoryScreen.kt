package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.MonetizationOn
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.theme.SomadhanBg
import com.example.ui.theme.SomadhanCardBg
import com.example.ui.theme.SomadhanDivider
import com.example.ui.theme.SomadhanOrange
import com.example.ui.theme.SomadhanSuccess
import com.example.ui.theme.SomadhanTextHint
import com.example.ui.theme.SomadhanTextPrimary
import com.example.ui.theme.SomadhanTextSecondary
import com.example.ui.viewmodel.SomadhanViewModel
import com.example.util.DistanceUtil
import com.example.util.Formatters
import kotlin.math.ceil

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TransactionHistoryScreen(
    viewModel: SomadhanViewModel,
    onNavigateBack: () -> Unit
) {
    val currentUser by viewModel.currentUser.collectAsStateWithLifecycle()
    val transactions by viewModel.userTransactions.collectAsStateWithLifecycle()
    val allProblems by viewModel.allProblems.collectAsStateWithLifecycle()
    val userEscrows by viewModel.userEscrows.collectAsStateWithLifecycle()
    val allAdditionalCharges by viewModel.allAdditionalCharges.collectAsStateWithLifecycle()
    val currentUserId = currentUser?.id ?: ""

    val pageSize = 10
    var currentPage by remember { mutableIntStateOf(1) }

    val totalItems = transactions.size
    val totalPages = if (totalItems > 0) ceil(totalItems.toDouble() / pageSize).toInt() else 1

    // Adjust currentPage if out of bounds
    val safePage = currentPage.coerceIn(1, totalPages)
    val startIndex = (safePage - 1) * pageSize
    val paginatedList = remember(transactions, safePage) {
        transactions.drop(startIndex).take(pageSize)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "সকল লেনদেনের ইতিহাস",
                        fontWeight = FontWeight.Bold,
                        fontSize = 17.sp,
                        color = SomadhanTextPrimary
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onNavigateBack,
                        modifier = Modifier.testTag("transaction_history_back_btn")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back",
                            tint = SomadhanTextPrimary
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = SomadhanCardBg)
            )
        },
        containerColor = SomadhanBg
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp)
        ) {
            item {
                Spacer(modifier = Modifier.height(14.dp))

                // Summary Stats Card
                Card(
                    colors = CardDefaults.cardColors(containerColor = SomadhanCardBg),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, SomadhanDivider, RoundedCornerShape(12.dp))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                text = "মোট লেনদেন",
                                fontSize = 12.sp,
                                color = SomadhanTextSecondary
                            )
                            Text(
                                text = "${DistanceUtil.toBengaliDigits(totalItems.toString())} টি",
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold,
                                color = SomadhanOrange
                            )
                        }

                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                text = "বর্তমান পৃষ্ঠা",
                                fontSize = 12.sp,
                                color = SomadhanTextSecondary
                            )
                            Text(
                                text = "${DistanceUtil.toBengaliDigits(safePage.toString())} / ${DistanceUtil.toBengaliDigits(totalPages.toString())}",
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                                color = SomadhanTextPrimary
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))
            }

            if (totalItems == 0) {
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = SomadhanCardBg),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, SomadhanDivider, RoundedCornerShape(12.dp))
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(36.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "এখনও কোনো লেনদেনের তথ্য নেই।",
                                fontSize = 14.sp,
                                color = SomadhanTextHint
                            )
                        }
                    }
                }
            } else {
                items(paginatedList) { trx ->
                    val isEarning = (currentUserId == trx.solverId)
                    val displayTitle = trx.problemTitle.ifBlank { "সমস্যা সমাধান লেনদেন" }

                    val escrow = userEscrows.find { it.problemId == trx.problemId }
                    val problem = allProblems.find { it.id == trx.problemId }
                    val acceptedExtraCharges = allAdditionalCharges.filter { it.problemId == trx.problemId && it.status == "ACCEPTED" }.sumOf { it.amount }

                    val extraAmt = if (escrow != null && escrow.extraAmount > 0.0) {
                        escrow.extraAmount
                    } else if (acceptedExtraCharges > 0.0) {
                        acceptedExtraCharges
                    } else if (problem != null && problem.releaseRequestExtraAmount > 0.0) {
                        problem.releaseRequestExtraAmount
                    } else {
                        0.0
                    }

                    val baseBidAmt = if (escrow != null && escrow.baseAmount > 0.0) {
                        escrow.baseAmount
                    } else if (problem?.acceptedAmount != null && problem.acceptedAmount > 0.0) {
                        problem.acceptedAmount
                    } else {
                        (trx.grossAmount - extraAmt).coerceAtLeast(0.0)
                    }

                    val finalExtra = if (extraAmt > 0.0 && baseBidAmt + extraAmt == trx.grossAmount) {
                        extraAmt
                    } else if (trx.grossAmount > baseBidAmt && baseBidAmt > 0.0) {
                        (trx.grossAmount - baseBidAmt)
                    } else {
                        extraAmt
                    }
                    val finalBid = (trx.grossAmount - finalExtra).coerceAtLeast(0.0)

                    Card(
                        colors = CardDefaults.cardColors(containerColor = SomadhanCardBg),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 5.dp)
                            .border(1.dp, SomadhanDivider, RoundedCornerShape(12.dp))
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(36.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(if (isEarning) SomadhanSuccess.copy(alpha = 0.12f) else SomadhanOrange.copy(alpha = 0.12f)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = if (isEarning) Icons.Default.MonetizationOn else Icons.Default.ReceiptLong,
                                            contentDescription = null,
                                            tint = if (isEarning) SomadhanSuccess else SomadhanOrange,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Column {
                                        Text(
                                            text = displayTitle,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = SomadhanTextPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "আইডি: ${trx.id.take(12)}",
                                            fontSize = 11.sp,
                                            color = SomadhanTextSecondary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }

                                Column(horizontalAlignment = Alignment.End) {
                                    Text(
                                        text = "${if (isEarning) "+ " else "- "}৳ ${DistanceUtil.toBengaliDigits((if (isEarning) trx.netAmount else trx.grossAmount).toInt().toString())}",
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (isEarning) SomadhanSuccess else SomadhanOrange
                                    )
                                    Text(
                                        text = Formatters.formatDateBengali(trx.timestamp),
                                        fontSize = 10.sp,
                                        color = SomadhanTextHint
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.height(10.dp))

                            // Breakdown section with Bid Amount, Extra Amount, and Total Amount
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Color(0xFFF1F5F9))
                                    .border(0.5.dp, Color(0xFFE2E8F0), RoundedCornerShape(8.dp))
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "বিড চুক্তি মূল্য: ৳${DistanceUtil.toBengaliDigits(finalBid.toInt().toString())}",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = SomadhanTextPrimary
                                    )
                                    if (finalExtra > 0.0) {
                                        Text(
                                            text = "অতিরিক্ত বিল: +৳${DistanceUtil.toBengaliDigits(finalExtra.toInt().toString())}",
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = SomadhanOrange
                                        )
                                    } else {
                                        Text(
                                            text = "অতিরিক্ত বিল: ৳০",
                                            fontSize = 11.sp,
                                            color = SomadhanTextSecondary
                                        )
                                    }
                                }

                                Column(horizontalAlignment = Alignment.End) {
                                    Text(
                                        text = "সর্বমোট লেনদেন: ৳${DistanceUtil.toBengaliDigits(trx.grossAmount.toInt().toString())}",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (isEarning) SomadhanSuccess else Color(0xFF1E293B)
                                    )
                                    if (isEarning && trx.commissionAmount > 0.0) {
                                        Text(
                                            text = "ফি (${DistanceUtil.toBengaliDigits(trx.commissionPercent.toInt().toString())}%): -৳${DistanceUtil.toBengaliDigits(trx.commissionAmount.toInt().toString())} (নিট: ৳${DistanceUtil.toBengaliDigits(trx.netAmount.toInt().toString())})",
                                            fontSize = 10.sp,
                                            color = Color(0xFF64748B)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Pagination Controls (Only if totalPages > 1)
                if (totalPages > 1) {
                    item {
                        Spacer(modifier = Modifier.height(16.dp))

                        Card(
                            colors = CardDefaults.cardColors(containerColor = SomadhanCardBg),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(1.dp, SomadhanDivider, RoundedCornerShape(12.dp))
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedButton(
                                    onClick = { if (safePage > 1) currentPage = safePage - 1 },
                                    enabled = safePage > 1,
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier.testTag("prev_page_btn")
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                        contentDescription = "Previous",
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("আগের পৃষ্ঠা", fontSize = 12.sp)
                                }

                                Text(
                                    text = "পৃষ্ঠা ${DistanceUtil.toBengaliDigits(safePage.toString())} / ${DistanceUtil.toBengaliDigits(totalPages.toString())}",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = SomadhanTextPrimary
                                )

                                Button(
                                    onClick = { if (safePage < totalPages) currentPage = safePage + 1 },
                                    enabled = safePage < totalPages,
                                    colors = ButtonDefaults.buttonColors(containerColor = SomadhanOrange),
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier.testTag("next_page_btn")
                                ) {
                                    Text("পরের পৃষ্ঠা", fontSize = 12.sp, color = Color.White)
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                                        contentDescription = "Next",
                                        tint = Color.White,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            item {
                Spacer(modifier = Modifier.height(28.dp))
            }
        }
    }
}
