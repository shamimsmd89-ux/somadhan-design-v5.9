package com.example.ui.screens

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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Gavel
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.LocalOffer
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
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
import com.example.data.entity.BidEntity
import com.example.data.entity.ProblemEntity
import com.example.ui.components.CategoryIconHelper
import com.example.ui.components.RealtimeLocationBar
import com.example.ui.components.SomadhanPullToRefresh
import com.example.ui.theme.SomadhanBg
import com.example.ui.theme.SomadhanCardBg
import com.example.ui.theme.SomadhanDivider
import com.example.ui.theme.SomadhanOrange
import com.example.ui.theme.SomadhanOrangeLight
import com.example.ui.theme.SomadhanSuccess
import com.example.ui.theme.SomadhanTextHint
import com.example.ui.theme.SomadhanTextPrimary
import com.example.ui.theme.SomadhanTextSecondary
import com.example.ui.viewmodel.SomadhanViewModel
import com.example.util.DistanceUtil
import com.example.util.Formatters
import kotlin.math.ceil
import kotlin.math.min

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SolverMyBidsScreen(
    viewModel: SomadhanViewModel,
    onNavigateBack: () -> Unit,
    onProblemClick: (String) -> Unit,
    initialTab: Int = 0
) {
    val currentUser by viewModel.currentUser.collectAsStateWithLifecycle()
    val allBids by viewModel.allBids.collectAsStateWithLifecycle()
    val solverBidsState by viewModel.solverBids.collectAsStateWithLifecycle()
    val allProblems by viewModel.allProblems.collectAsStateWithLifecycle()
    val allCategories by viewModel.allCategories.collectAsStateWithLifecycle()
    val liveLocation by viewModel.liveLocation.collectAsStateWithLifecycle()
    val isLocationUpdating by viewModel.isLocationUpdating.collectAsStateWithLifecycle()
    val isRefreshing by viewModel.isRefreshing.collectAsStateWithLifecycle()

    val coroutineScope = rememberCoroutineScope()
    val pagerState = rememberPagerState(initialPage = initialTab.coerceIn(0, 2), pageCount = { 3 })
    var selectedCategoryFilter by rememberSaveable { mutableStateOf<String?>(null) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var showCategoryFilterDialog by remember { mutableStateOf(false) }
    var currentPage by rememberSaveable { mutableIntStateOf(1) }
    val pageSize = 10

    // Bids for this solver (fallback to allBids filtered by solverId if solverBidsState is empty)
    val currentUserId = currentUser?.id ?: ""
    val myBids = remember(currentUser, solverBidsState, allBids) {
        if (solverBidsState.isNotEmpty()) {
            solverBidsState
        } else if (currentUserId.isNotBlank()) {
            allBids.filter { it.solverId == currentUserId }
        } else {
            emptyList()
        }.sortedByDescending { it.createdAt }
    }

    // 1. চলামান (Pending & Problem is still OPEN with no accepted bids)
    val pendingBids = remember(myBids, allProblems) {
        myBids.filter { bid ->
            val prob = allProblems.find { it.id == bid.problemId }
            val isBidPending = bid.status == "PENDING"
            val isPostOpen = prob != null && prob.status == "OPEN"
            val noBidAcceptedYet = prob != null && prob.acceptedBidId.isNullOrBlank() && prob.acceptedSolverId.isNullOrBlank()
            isBidPending && isPostOpen && noBidAcceptedYet
        }
    }

    // 2. অ্যাকসেপ্টেড (Accepted Bids)
    val acceptedBids = remember(myBids, allProblems) {
        myBids.filter { bid ->
            val prob = allProblems.find { it.id == bid.problemId }
            bid.status == "ACCEPTED" || (prob != null && prob.acceptedBidId == bid.id)
        }
    }

    // 3. বাতিল (Cancelled / Rejected by solver or user, or post closed / another solver chosen / completed)
    val cancelledBids = remember(myBids, allProblems, currentUserId) {
        myBids.filter { bid ->
            val prob = allProblems.find { it.id == bid.problemId }
            val isExplicitlyAccepted = bid.status == "ACCEPTED" || (prob != null && prob.acceptedBidId == bid.id)
            if (isExplicitlyAccepted) {
                false
            } else if (bid.status == "CANCELLED" || bid.status == "REJECTED") {
                true
            } else {
                // Was PENDING, but post is no longer open for bidding (completed, cancelled, or another solver's bid was accepted)
                val isPostCancelled = prob?.status == "CANCELLED"
                val isPostCompleted = prob?.status == "COMPLETED"
                val anotherSolverAccepted = prob != null && (
                    (!prob.acceptedBidId.isNullOrBlank() && prob.acceptedBidId != bid.id) ||
                    (!prob.acceptedSolverId.isNullOrBlank() && prob.acceptedSolverId != currentUserId) ||
                    (prob.status == "IN_PROGRESS" && prob.acceptedBidId != bid.id)
                )
                val isProblemMissing = prob == null
                isPostCancelled || isPostCompleted || anotherSolverAccepted || isProblemMissing
            }
        }
    }

    // Reset pagination when tab or filter changes
    LaunchedEffect(pagerState.currentPage, selectedCategoryFilter, searchQuery) {
        currentPage = 1
    }

    val currentTabBids = when (pagerState.currentPage) {
        0 -> pendingBids
        1 -> acceptedBids
        else -> cancelledBids
    }

    // Filter by Category and Search query
    val filteredBids = remember(currentTabBids, selectedCategoryFilter, searchQuery, allProblems) {
        var list = currentTabBids

        if (!selectedCategoryFilter.isNullOrBlank()) {
            list = list.filter { bid ->
                val prob = allProblems.find { it.id == bid.problemId }
                prob?.categoryId == selectedCategoryFilter
            }
        }

        if (searchQuery.isNotBlank()) {
            val q = searchQuery.trim().lowercase()
            list = list.filter { bid ->
                val prob = allProblems.find { it.id == bid.problemId }
                val titleMatch = prob?.title?.lowercase()?.contains(q) == true
                val catMatch = prob?.categoryName?.lowercase()?.contains(q) == true
                val msgMatch = bid.message.lowercase().contains(q)
                val amountMatch = bid.amount.toString().contains(q) || DistanceUtil.toBengaliDigits(bid.amount.toInt().toString()).contains(q)
                titleMatch || catMatch || msgMatch || amountMatch
            }
        }
        list
    }

    val totalPages = if (filteredBids.isEmpty()) 1 else ceil(filteredBids.size.toDouble() / pageSize).toInt()
    val safePage = currentPage.coerceIn(1, totalPages)
    val startIndex = (safePage - 1) * pageSize
    val endIndex = min(startIndex + pageSize, filteredBids.size)
    val paginatedBids = if (filteredBids.isNotEmpty() && startIndex < filteredBids.size) {
        filteredBids.subList(startIndex, endIndex)
    } else {
        emptyList()
    }

    // Category Filter Dialog
    if (showCategoryFilterDialog) {
        AlertDialog(
            onDismissRequest = { showCategoryFilterDialog = false },
            title = {
                Text(
                    text = "ক্যাটাগরি ফিল্টার",
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp,
                    color = SomadhanTextPrimary
                )
            },
            text = {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    item {
                        val isSelected = selectedCategoryFilter == null
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (isSelected) SomadhanOrangeLight else Color(0xFFF9FAFB))
                                .border(
                                    1.dp,
                                    if (isSelected) SomadhanOrange else Color(0xFFE5E7EB),
                                    RoundedCornerShape(10.dp)
                                )
                                .clickable {
                                    selectedCategoryFilter = null
                                    currentPage = 1
                                    showCategoryFilterDialog = false
                                }
                                .padding(horizontal = 14.dp, vertical = 10.dp)
                        ) {
                            Text(
                                text = "সব ক্যাটাগরি",
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                fontSize = 13.5.sp,
                                color = if (isSelected) SomadhanOrange else SomadhanTextPrimary
                            )
                            Text(
                                text = "(${DistanceUtil.toBengaliDigits(currentTabBids.size.toString())}টি)",
                                fontSize = 12.sp,
                                color = if (isSelected) SomadhanOrange else SomadhanTextSecondary
                            )
                        }
                    }

                    items(allCategories) { cat ->
                        val isSelected = selectedCategoryFilter == cat.id
                        val count = currentTabBids.count { bid ->
                            val prob = allProblems.find { it.id == bid.problemId }
                            prob?.categoryId == cat.id
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (isSelected) SomadhanOrangeLight else Color(0xFFF9FAFB))
                                .border(
                                    1.dp,
                                    if (isSelected) SomadhanOrange else Color(0xFFE5E7EB),
                                    RoundedCornerShape(10.dp)
                                )
                                .clickable {
                                    selectedCategoryFilter = cat.id
                                    currentPage = 1
                                    showCategoryFilterDialog = false
                                }
                                .padding(horizontal = 14.dp, vertical = 10.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = CategoryIconHelper.getIcon(cat.iconName),
                                    contentDescription = null,
                                    tint = if (isSelected) SomadhanOrange else SomadhanTextSecondary,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = cat.nameBangla,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                    fontSize = 13.5.sp,
                                    color = if (isSelected) SomadhanOrange else SomadhanTextPrimary
                                )
                            }
                            Text(
                                text = "(${DistanceUtil.toBengaliDigits(count.toString())}টি)",
                                fontSize = 12.sp,
                                color = if (isSelected) SomadhanOrange else SomadhanTextSecondary
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showCategoryFilterDialog = false }) {
                    Text("বন্ধ করুন", color = SomadhanOrange, fontWeight = FontWeight.Bold)
                }
            },
            containerColor = Color.White,
            shape = RoundedCornerShape(16.dp)
        )
    }

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .imePadding(),
        topBar = {
            Column {
                TopAppBar(
                    title = {
                        Column {
                            Text(
                                text = "আমার বিড",
                                fontWeight = FontWeight.Bold,
                                fontSize = 17.sp,
                                color = SomadhanTextPrimary
                            )
                            Text(
                                text = "সকল প্রস্তাবিত বিডের বিবরণ ও অবস্থা",
                                fontSize = 11.5.sp,
                                color = SomadhanTextSecondary
                            )
                        }
                    },
                    navigationIcon = {
                        IconButton(
                            onClick = onNavigateBack,
                            modifier = Modifier.testTag("back_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "ফিরে যান",
                                tint = SomadhanTextPrimary
                            )
                        }
                    },
                    actions = {
                        IconButton(
                            onClick = { showCategoryFilterDialog = true },
                            modifier = Modifier.testTag("filter_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.FilterList,
                                contentDescription = "ক্যাটাগরি ফিল্টার",
                                tint = if (selectedCategoryFilter != null) SomadhanOrange else SomadhanTextPrimary
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = SomadhanBg
                    )
                )

                // Tabs: 0 -> চলমান, 1 -> অ্যাকসেপ্টেড, 2 -> বাতিল
                TabRow(
                    selectedTabIndex = pagerState.currentPage,
                    containerColor = SomadhanBg,
                    contentColor = SomadhanOrange,
                    indicator = { tabPositions ->
                        TabRowDefaults.SecondaryIndicator(
                            modifier = Modifier.tabIndicatorOffset(tabPositions[pagerState.currentPage]),
                            color = SomadhanOrange,
                            height = 3.dp
                        )
                    },
                    divider = {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(1.dp)
                                .background(SomadhanDivider)
                        )
                    }
                ) {
                    Tab(
                        selected = pagerState.currentPage == 0,
                        onClick = {
                            coroutineScope.launch {
                                pagerState.animateScrollToPage(0)
                            }
                        },
                        modifier = Modifier.testTag("tab_pending_bids"),
                        text = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = "চলমান",
                                    fontSize = 13.5.sp,
                                    fontWeight = if (pagerState.currentPage == 0) FontWeight.Bold else FontWeight.Medium,
                                    color = if (pagerState.currentPage == 0) SomadhanOrange else SomadhanTextSecondary
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(
                                            if (pagerState.currentPage == 0) SomadhanOrange.copy(alpha = 0.15f)
                                             else Color(0xFFF3F4F6)
                                        )
                                        .padding(horizontal = 6.dp, vertical = 2.dp)
                                ) {
                                    Text(
                                        text = DistanceUtil.toBengaliDigits(pendingBids.size.toString()),
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (pagerState.currentPage == 0) SomadhanOrange else SomadhanTextSecondary
                                    )
                                }
                            }
                        }
                    )

                    Tab(
                        selected = pagerState.currentPage == 1,
                        onClick = {
                            coroutineScope.launch {
                                pagerState.animateScrollToPage(1)
                            }
                        },
                        modifier = Modifier.testTag("tab_accepted_bids"),
                        text = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = "অ্যাকসেপ্টেড",
                                    fontSize = 13.5.sp,
                                    fontWeight = if (pagerState.currentPage == 1) FontWeight.Bold else FontWeight.Medium,
                                    color = if (pagerState.currentPage == 1) SomadhanSuccess else SomadhanTextSecondary
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(
                                            if (pagerState.currentPage == 1) SomadhanSuccess.copy(alpha = 0.15f)
                                            else Color(0xFFF3F4F6)
                                        )
                                        .padding(horizontal = 6.dp, vertical = 2.dp)
                                ) {
                                    Text(
                                        text = DistanceUtil.toBengaliDigits(acceptedBids.size.toString()),
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (pagerState.currentPage == 1) SomadhanSuccess else SomadhanTextSecondary
                                    )
                                }
                            }
                        }
                    )

                    Tab(
                        selected = pagerState.currentPage == 2,
                        onClick = {
                            coroutineScope.launch {
                                pagerState.animateScrollToPage(2)
                            }
                        },
                        modifier = Modifier.testTag("tab_cancelled_bids"),
                        text = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = "বাতিল",
                                    fontSize = 13.5.sp,
                                    fontWeight = if (pagerState.currentPage == 2) FontWeight.Bold else FontWeight.Medium,
                                    color = if (pagerState.currentPage == 2) Color(0xFFDC2626) else SomadhanTextSecondary
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(
                                            if (pagerState.currentPage == 2) Color(0xFFFEE2E2)
                                            else Color(0xFFF3F4F6)
                                        )
                                        .padding(horizontal = 6.dp, vertical = 2.dp)
                                ) {
                                    Text(
                                        text = DistanceUtil.toBengaliDigits(cancelledBids.size.toString()),
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (pagerState.currentPage == 2) Color(0xFFDC2626) else SomadhanTextSecondary
                                    )
                                }
                            }
                        }
                    )
                }
            }
        },
        containerColor = SomadhanBg
    ) { paddingValues ->
        HorizontalPager(
            state = pagerState,
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
        ) { pageIndex ->
            val pageRawBids = when (pageIndex) {
                0 -> pendingBids
                1 -> acceptedBids
                else -> cancelledBids
            }

            val pageFilteredBids = remember(pageRawBids, selectedCategoryFilter, searchQuery, allProblems) {
                var list = pageRawBids

                if (!selectedCategoryFilter.isNullOrBlank()) {
                    list = list.filter { bid ->
                        val prob = allProblems.find { it.id == bid.problemId }
                        prob?.categoryId == selectedCategoryFilter
                    }
                }

                if (searchQuery.isNotBlank()) {
                    val q = searchQuery.trim().lowercase()
                    list = list.filter { bid ->
                        val prob = allProblems.find { it.id == bid.problemId }
                        val titleMatch = prob?.title?.lowercase()?.contains(q) == true
                        val catMatch = prob?.categoryName?.lowercase()?.contains(q) == true
                        val msgMatch = bid.message.lowercase().contains(q)
                        val amountMatch = bid.amount.toString().contains(q) || DistanceUtil.toBengaliDigits(bid.amount.toInt().toString()).contains(q)
                        titleMatch || catMatch || msgMatch || amountMatch
                    }
                }
                list
            }

            val pageTotalPages = if (pageFilteredBids.isEmpty()) 1 else ceil(pageFilteredBids.size.toDouble() / pageSize).toInt()
            val pageSafePage = currentPage.coerceIn(1, pageTotalPages)
            val pageStartIndex = (pageSafePage - 1) * pageSize
            val pageEndIndex = min(pageStartIndex + pageSize, pageFilteredBids.size)
            val pagePaginatedBids = if (pageFilteredBids.isNotEmpty() && pageStartIndex < pageFilteredBids.size) {
                pageFilteredBids.subList(pageStartIndex, pageEndIndex)
            } else {
                emptyList()
            }

            SomadhanPullToRefresh(
                isRefreshing = isRefreshing,
                onRefresh = { viewModel.refreshData() },
                modifier = Modifier.fillMaxSize()
            ) {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("solver_my_bids_list"),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // Real-time location & tracking ticker
                    item {
                        RealtimeLocationBar(
                            locationAddress = liveLocation.address,
                            isSolver = true,
                            onRefresh = { viewModel.refreshLiveLocation(showToast = true) },
                            isUpdating = isLocationUpdating
                        )
                    }

                    // Search & Filter Header
                    item {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                placeholder = {
                                    Text("সমস্যার শিরোনাম, বার্তা বা অ্যামাউন্ট দিয়ে খুঁজুন...", fontSize = 12.5.sp, color = SomadhanTextHint)
                                },
                                leadingIcon = {
                                    Icon(Icons.Default.Search, contentDescription = "Search", tint = SomadhanTextSecondary, modifier = Modifier.size(18.dp))
                                },
                                trailingIcon = {
                                    if (searchQuery.isNotBlank()) {
                                        IconButton(onClick = { searchQuery = "" }) {
                                            Icon(Icons.Default.Clear, contentDescription = "Clear", tint = SomadhanTextSecondary, modifier = Modifier.size(16.dp))
                                        }
                                    }
                                },
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = SomadhanOrange,
                                    unfocusedBorderColor = SomadhanDivider,
                                    focusedContainerColor = SomadhanCardBg,
                                    unfocusedContainerColor = SomadhanCardBg
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("search_bids_input")
                            )

                            // Active filter chips
                            if (selectedCategoryFilter != null) {
                                val cat = allCategories.find { it.id == selectedCategoryFilter }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(SomadhanOrangeLight)
                                        .border(1.dp, SomadhanOrange.copy(alpha = 0.4f), RoundedCornerShape(8.dp))
                                        .padding(horizontal = 10.dp, vertical = 5.dp)
                                ) {
                                    Text(
                                        text = "ক্যাটাগরি: ${cat?.nameBangla ?: "নির্বাচিত"}",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = SomadhanOrange
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Icon(
                                        imageVector = Icons.Default.Clear,
                                        contentDescription = "ফিল্টার মুছুন",
                                        tint = SomadhanOrange,
                                        modifier = Modifier
                                            .size(14.dp)
                                            .clickable { selectedCategoryFilter = null }
                                    )
                                }
                            }
                        }
                    }

                    // Summary Row
                    item {
                        val statusText = when (pageIndex) {
                            0 -> "চলমান বিড (${DistanceUtil.toBengaliDigits(pageFilteredBids.size.toString())}টি)"
                            1 -> "অ্যাকসেপ্টেড বিড (${DistanceUtil.toBengaliDigits(pageFilteredBids.size.toString())}টি)"
                            else -> "বাতিলকৃত বিড (${DistanceUtil.toBengaliDigits(pageFilteredBids.size.toString())}টি)"
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 2.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = statusText,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                color = SomadhanTextPrimary
                            )

                            if (pageTotalPages > 1) {
                                Text(
                                    text = "পৃষ্ঠা ${DistanceUtil.toBengaliDigits(pageSafePage.toString())}/${DistanceUtil.toBengaliDigits(pageTotalPages.toString())}",
                                    fontSize = 12.sp,
                                    color = SomadhanTextSecondary
                                )
                            }
                        }
                    }

                    // Bid Cards
                    if (pagePaginatedBids.isEmpty()) {
                        item {
                            SolverMyBidEmptyState(
                                tabIndex = pageIndex,
                                hasFilter = selectedCategoryFilter != null || searchQuery.isNotBlank(),
                                onClearFilter = {
                                    selectedCategoryFilter = null
                                    searchQuery = ""
                                }
                            )
                        }
                    } else {
                        items(pagePaginatedBids, key = { it.id }) { bid ->
                            val matchingProblem = allProblems.find { it.id == bid.problemId }
                            SolverBidItemCard(
                                bid = bid,
                                problem = matchingProblem,
                                currentUserId = currentUserId,
                                tabIndex = pageIndex,
                                onProblemClick = { onProblemClick(bid.problemId) },
                                onWithdrawBid = null
                            )
                        }
                    }

                    // Pagination Controls
                    if (pageTotalPages > 1) {
                        item {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedButton(
                                    onClick = { if (pageSafePage > 1) currentPage = pageSafePage - 1 },
                                    enabled = pageSafePage > 1,
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.testTag("prev_page_button")
                                ) {
                                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("পূর্ববর্তী", fontSize = 12.sp)
                                }

                                Text(
                                    text = "${DistanceUtil.toBengaliDigits(pageSafePage.toString())} / ${DistanceUtil.toBengaliDigits(pageTotalPages.toString())}",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = SomadhanTextPrimary
                                )

                                OutlinedButton(
                                    onClick = { if (pageSafePage < pageTotalPages) currentPage = pageSafePage + 1 },
                                    enabled = pageSafePage < pageTotalPages,
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.testTag("next_page_button")
                                ) {
                                    Text("পরবর্তী", fontSize = 12.sp)
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null, modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                    }

                    item {
                        Spacer(modifier = Modifier.height(16.dp))
                    }
                }
            }
        }
    }
}

@Composable
fun SolverBidItemCard(
    bid: BidEntity,
    problem: ProblemEntity?,
    currentUserId: String = "",
    tabIndex: Int = 0,
    onProblemClick: () -> Unit,
    onWithdrawBid: ((BidEntity) -> Unit)? = null
) {
    var showWithdrawConfirmDialog by remember { mutableStateOf(false) }

    val isExplicitlyAccepted = bid.status == "ACCEPTED" || (problem != null && problem.acceptedBidId == bid.id)
    val isPendingOpen = bid.status == "PENDING" && problem != null && problem.status == "OPEN" && problem.acceptedBidId.isNullOrBlank() && problem.acceptedSolverId.isNullOrBlank()

    val statusColor = when {
        isExplicitlyAccepted -> SomadhanSuccess
        isPendingOpen -> SomadhanOrange
        else -> Color(0xFFDC2626)
    }

    val statusBg = when {
        isExplicitlyAccepted -> Color(0xFFECFDF5)
        isPendingOpen -> SomadhanOrangeLight
        else -> Color(0xFFFEF2F2)
    }

    val statusLabel = when {
        isExplicitlyAccepted -> "অ্যাকসেপ্টেড"
        isPendingOpen -> "চলমান বিড"
        bid.status == "CANCELLED" -> "প্রত্যাহারকৃত"
        bid.status == "REJECTED" -> "প্রত্যাখ্যাত"
        problem?.status == "CANCELLED" -> "পোস্ট বাতিল"
        problem?.status == "COMPLETED" -> "কাজ সম্পন্ন"
        problem != null && (!problem.acceptedBidId.isNullOrBlank() && problem.acceptedBidId != bid.id) -> "অন্য সমাধানকারী গৃহীত"
        problem != null && (problem.status == "IN_PROGRESS" && problem.acceptedBidId != bid.id) -> "অন্য সমাধানকারী গৃহীত"
        else -> "বাতিলকৃত"
    }

    val statusNote = when {
        isExplicitlyAccepted -> "ক্লায়েন্ট আপনার প্রস্তাব গ্রহণ করেছেন।"
        isPendingOpen -> "ক্লায়েন্টের সিদ্ধান্তের অপেক্ষায় রয়েছে।"
        bid.status == "CANCELLED" -> "আপনি এই বিডটি প্রত্যাহার করেছেন।"
        bid.status == "REJECTED" -> "ক্লায়েন্ট আপনার প্রস্তাবটি প্রত্যাখ্যান করেছেন।"
        problem?.status == "CANCELLED" -> "ক্লায়েন্ট এই সমস্যা পোস্টটি বাতিল করেছেন।"
        problem?.status == "COMPLETED" -> "অন্য সমাধানকারীর মাধ্যমে কাজ সম্পন্ন হয়েছে।"
        problem != null && (!problem.acceptedBidId.isNullOrBlank() && problem.acceptedBidId != bid.id) -> "ক্লায়েন্ট অন্য সমাধানকারীর প্রস্তাব গ্রহণ করেছেন।"
        problem != null && (problem.status == "IN_PROGRESS" && problem.acceptedBidId != bid.id) -> "ক্লায়েন্ট অন্য সমাধানকারীর সাথে কাজটি শুরু করেছেন।"
        else -> null
    }

    val statusIcon = when {
        isExplicitlyAccepted -> Icons.Default.CheckCircle
        isPendingOpen -> Icons.Default.LocalOffer
        else -> Icons.Default.Cancel
    }

    if (showWithdrawConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showWithdrawConfirmDialog = false },
            title = {
                Text(
                    text = "বিড প্রত্যাহার করতে চান?",
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp,
                    color = SomadhanTextPrimary
                )
            },
            text = {
                Text(
                    text = "আপনি কি নিশ্চিত যে আপনি এই সমস্যার জন্য করা আপনার বিডটি বাতিল বা প্রত্যাহার করতে চান? প্রত্যাহার করলে এটি বাতিল ট্যাবে চলে যাবে।",
                    fontSize = 13.5.sp,
                    color = SomadhanTextSecondary,
                    lineHeight = 20.sp
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showWithdrawConfirmDialog = false
                        onWithdrawBid?.invoke(bid)
                    }
                ) {
                    Text("হ্যাঁ, প্রত্যাহার করুন", color = Color(0xFFDC2626), fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showWithdrawConfirmDialog = false }) {
                    Text("না", color = SomadhanTextPrimary)
                }
            },
            containerColor = Color.White,
            shape = RoundedCornerShape(16.dp)
        )
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onProblemClick() }
            .testTag("bid_card_${bid.id}"),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = SomadhanCardBg),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, SomadhanDivider)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Header: Category, Urgency & Status Badge
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f, fill = false)
                ) {
                    val categoryName = problem?.categoryName?.ifBlank { "সাধারণ সমস্যা" } ?: "সাধারণ কাজ"
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color(0xFFEFF6FF))
                            .padding(horizontal = 7.dp, vertical = 3.dp)
                    ) {
                        Text(
                            text = categoryName,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFF1D4ED8),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    if (problem?.urgency != null && problem.urgency != "সাধারণ") {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(Color(0xFFFEF2F2))
                                .padding(horizontal = 6.dp, vertical = 3.dp)
                        ) {
                            Text(
                                text = problem.urgency,
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFFDC2626)
                            )
                        }
                    }
                }

                // Status Badge
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(statusBg)
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Icon(
                        imageVector = statusIcon,
                        contentDescription = null,
                        tint = statusColor,
                        modifier = Modifier.size(13.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = statusLabel,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = statusColor
                    )
                }
            }

            // Problem Title
            val titleText = problem?.title?.ifBlank { "সমস্যার শিরোনাম নেই" } ?: "সমস্যার বিস্তারিত জানতে চাপ দিন"
            Text(
                text = titleText,
                fontSize = 14.5.sp,
                fontWeight = FontWeight.Bold,
                color = SomadhanTextPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            // Problem Location if available
            val locationText = if (problem != null) {
                if (problem.isPhysical) {
                    problem.userAddress.ifBlank { "নির্দিষ্ট ঠিকানা দেওয়া হয়নি" }
                } else {
                    "অনলাইন / রিমোট সমাধান"
                }
            } else {
                null
            }

            if (!locationText.isNullOrBlank()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(
                        imageVector = Icons.Default.LocationOn,
                        contentDescription = null,
                        tint = SomadhanTextSecondary,
                        modifier = Modifier.size(13.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = locationText,
                        fontSize = 11.5.sp,
                        color = SomadhanTextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // Key details container: Bid Amount vs Post Budget & Delivery Time
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0xFFF9FAFB))
                    .border(1.dp, Color(0xFFF1F5F9), RoundedCornerShape(10.dp))
                    .padding(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Bid Amount
                    Column {
                        Text(
                            text = "আপনার বিড মূল্য",
                            fontSize = 11.sp,
                            color = SomadhanTextSecondary
                        )
                        Text(
                            text = Formatters.formatTaka(bid.amount),
                            fontSize = 15.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = SomadhanOrange
                        )
                    }

                    // Estimated Duration / Time
                    if (bid.estimatedTime.isNotBlank()) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = "সময়সীমা",
                                fontSize = 11.sp,
                                color = SomadhanTextSecondary
                            )
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Default.AccessTime,
                                    contentDescription = null,
                                    tint = SomadhanTextSecondary,
                                    modifier = Modifier.size(12.dp)
                                )
                                Spacer(modifier = Modifier.width(3.dp))
                                Text(
                                    text = DistanceUtil.toBengaliDigits(bid.estimatedTime),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = SomadhanTextPrimary
                                )
                            }
                        }
                    }

                    // Post Budget Range
                    if (problem != null) {
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                text = "পোস্টের বাজেট",
                                fontSize = 11.sp,
                                color = SomadhanTextSecondary
                            )
                            Text(
                                text = Formatters.formatTakaRange(problem.minBudget, problem.maxBudget),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                color = SomadhanTextPrimary
                            )
                        }
                    }
                }
            }

            // Bid Message Note
            if (bid.message.isNotBlank()) {
                Text(
                    text = "প্রস্তাবনা: \"${bid.message}\"",
                    fontSize = 12.sp,
                    color = SomadhanTextSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            // Status explanatory sub-note if present
            if (statusNote != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (isPendingOpen) Color(0xFFFFFBEB) else if (isExplicitlyAccepted) Color(0xFFF0FDF4) else Color(0xFFFEF2F2))
                        .padding(horizontal = 8.dp, vertical = 5.dp)
                ) {
                    Icon(
                        imageVector = if (isPendingOpen) Icons.Default.Info else if (isExplicitlyAccepted) Icons.Default.CheckCircle else Icons.Default.Cancel,
                        contentDescription = null,
                        tint = if (isPendingOpen) SomadhanOrange else if (isExplicitlyAccepted) SomadhanSuccess else Color(0xFFDC2626),
                        modifier = Modifier.size(12.dp)
                    )
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(
                        text = statusNote,
                        fontSize = 11.5.sp,
                        color = if (isPendingOpen) SomadhanTextPrimary else if (isExplicitlyAccepted) Color(0xFF166534) else Color(0xFF991B1B)
                    )
                }
            }

            // Footer: Submission Date & Actions
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "বিডের তারিখ: ${Formatters.formatDateBengali(bid.createdAt)}",
                    fontSize = 11.sp,
                    color = SomadhanTextHint
                )

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // In pending tab, allow withdrawing the bid
                    if (isPendingOpen && onWithdrawBid != null) {
                        TextButton(
                            onClick = { showWithdrawConfirmDialog = true },
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                            modifier = Modifier.height(28.dp)
                        ) {
                            Text(
                                text = "প্রত্যাহার করুন",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Color(0xFFDC2626)
                            )
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.clickable { onProblemClick() }
                    ) {
                        Text(
                            text = "বিস্তারিত দেখুন",
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = SomadhanOrange
                        )
                        Spacer(modifier = Modifier.width(2.dp))
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                            contentDescription = null,
                            tint = SomadhanOrange,
                            modifier = Modifier.size(13.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun SolverMyBidEmptyState(
    tabIndex: Int,
    hasFilter: Boolean,
    onClearFilter: () -> Unit
) {
    val title = when {
        hasFilter -> "কোনো ফলাফল পাওয়া যায়নি"
        tabIndex == 0 -> "কোনো চলমান বিড নেই"
        tabIndex == 1 -> "কোনো অ্যাকসেপ্টেড বিড নেই"
        else -> "কোনো বাতিলকৃত বিড নেই"
    }

    val subtitle = when {
        hasFilter -> "আপনার অনুসন্ধান বা ফিল্টারের সাথে মিলে এমন কোনো বিড নেই। ফিল্টার রিসেট করে দেখুন।"
        tabIndex == 0 -> "আপনি যে সকল সমস্যার জন্য বিড করেছেন কিন্তু ক্লায়েন্ট এখনও সিদ্ধান্ত নেয়নি, সেগুলো এখানে দেখা যাবে।"
        tabIndex == 1 -> "আপনার দেওয়া বিড ক্লায়েন্ট কর্তৃক গৃহীত হলে তা এখানে দৃশ্যমান হবে এবং আপনি কাজ শুরু করতে পারবেন।"
        else -> "ক্লায়েন্ট কর্তৃক বাতিল বা অন্য সমাধানকারী নির্বাচিত হলে সেই বিডগুলো এখানে সংরক্ষিত থাকে।"
    }

    val icon = when {
        hasFilter -> Icons.Default.Search
        tabIndex == 0 -> Icons.Default.LocalOffer
        tabIndex == 1 -> Icons.Default.CheckCircle
        else -> Icons.Default.Cancel
    }

    val iconColor = when {
        hasFilter -> SomadhanOrange
        tabIndex == 0 -> SomadhanOrange
        tabIndex == 1 -> SomadhanSuccess
        else -> SomadhanTextSecondary
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 24.dp),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = SomadhanCardBg),
        border = androidx.compose.foundation.BorderStroke(1.dp, SomadhanDivider)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Box(
                modifier = Modifier
                    .size(60.dp)
                    .clip(CircleShape)
                    .background(iconColor.copy(alpha = 0.12f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = iconColor,
                    modifier = Modifier.size(30.dp)
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

            Text(
                text = title,
                fontSize = 15.5.sp,
                fontWeight = FontWeight.Bold,
                color = SomadhanTextPrimary
            )

            Spacer(modifier = Modifier.height(6.dp))

            Text(
                text = subtitle,
                fontSize = 12.5.sp,
                color = SomadhanTextSecondary,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                lineHeight = 18.sp
            )

            if (hasFilter) {
                Spacer(modifier = Modifier.height(14.dp))
                OutlinedButton(
                    onClick = onClearFilter,
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("সব ফিল্টার মুছুন", fontSize = 12.sp, color = SomadhanOrange)
                }
            }
        }
    }
}
