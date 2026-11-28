package dev.airflix.nativeapp.ui.screens.iptv

import androidx.compose.animation.core.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ripple
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import dev.airflix.nativeapp.IptvChannel
import dev.airflix.nativeapp.IptvRepository
import dev.airflix.nativeapp.R
import dev.airflix.nativeapp.Source
import dev.airflix.nativeapp.TvProgram
import dev.airflix.nativeapp.TvScheduleService
import dev.airflix.nativeapp.ui.screens.AirFlixShimmer
import dev.airflix.nativeapp.ui.screens.StreamTarget
import dev.airflix.nativeapp.ui.screens.AirFlixCardShape
import dev.airflix.nativeapp.ui.screens.AirFlixEdge
import dev.airflix.nativeapp.ui.screens.AirFlixIcon
import dev.airflix.nativeapp.ui.screens.AirFlixSurface
import dev.airflix.nativeapp.ui.screens.AppleGlassDialog
import dev.airflix.nativeapp.ui.screens.LibraryEmptyState
import dev.airflix.nativeapp.ui.screens.NativePlayerDialog
import dev.airflix.nativeapp.ui.screens.PageHeader
import dev.airflix.nativeapp.ui.screens.springEdge
import kotlinx.coroutines.CancellationException

private const val ALL_COUNTRIES = "All countries"

internal enum class TvSection(val label: String) {
    Channels("Channels"),
    Shows("Shows"),
    Movies("Movies"),
    Series("Series"),
}

private val POPULAR_COUNTRIES = listOf(
    "India",
    "United States",
    "United Kingdom",
    "Canada",
    "Australia",
    "Germany",
    "France",
    "Spain",
    "Italy",
    "Japan",
    "Brazil",
    "Pakistan",
)

@Composable
internal fun IptvScreen() {
    val context = LocalContext.current
    val repository = remember(context) { IptvRepository(context) }
    val tvScheduleService = remember(context) { TvScheduleService(context) }
    var channels by remember { mutableStateOf(emptyList<IptvChannel>()) }
    var selectedCountry by rememberSaveable { mutableStateOf(ALL_COUNTRIES) }
    var section by rememberSaveable { mutableStateOf(TvSection.Channels) }
    var query by rememberSaveable { mutableStateOf("") }
    var countryPickerOpen by remember { mutableStateOf(false) }
    var countrySearchQuery by remember { mutableStateOf("") }
    var selectedChannel by remember { mutableStateOf<IptvChannel?>(null) }
    var loading by remember { mutableStateOf(true) }
    var failed by remember { mutableStateOf(false) }
    var refresh by remember { mutableIntStateOf(0) }
    var categoryPrograms by remember { mutableStateOf(emptyList<TvProgram>()) }
    var categoryLoading by remember { mutableStateOf(false) }

    val countries = remember(channels) {
        channels.groupingBy { it.country }.eachCount().entries
            .filter { it.key.isNotBlank() }
            .sortedBy { it.key.lowercase(java.util.Locale.ROOT) }
    }

    LaunchedEffect(repository, refresh) {
        loading = true
        failed = false
        try {
            channels = repository.load(forceRefresh = refresh > 0)
            if (selectedCountry != ALL_COUNTRIES && countries.none { it.key == selectedCountry }) {
                selectedCountry = ALL_COUNTRIES
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            failed = channels.isEmpty()
        } finally {
            loading = false
        }
    }

    val visible = remember(channels, selectedCountry, query) {
        channels.asSequence()
            .filter { selectedCountry == ALL_COUNTRIES || it.country == selectedCountry }
            .filter { query.isBlank() || it.name.contains(query.trim(), ignoreCase = true) || it.country.contains(query.trim(), ignoreCase = true) }
            .toList()
    }

    LaunchedEffect(section, selectedCountry, channels, refresh) {
        if (section != TvSection.Channels && visible.isNotEmpty()) {
            categoryLoading = true
            try {
                val catKey = when (section) {
                    TvSection.Shows -> "shows"
                    TvSection.Movies -> "movies"
                    TvSection.Series -> "series"
                    else -> "shows"
                }
                categoryPrograms = tvScheduleService.getProgramsForCategory(catKey, visible, selectedCountry)
            } catch (_: Exception) {
                categoryPrograms = emptyList()
            } finally {
                categoryLoading = false
            }
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
    ) {
        PageHeader(
            title = "TV",
            action = {
                IconButton(onClick = { refresh++ }, enabled = !loading && !categoryLoading) {
                    Icon(
                        painter = painterResource(R.drawable.provider_refresh),
                        contentDescription = "Refresh TV channels",
                        modifier = Modifier.size(20.dp),
                        tint = Color.White,
                    )
                }
            }
        )

        // Sub-Navigation Tabs: [ Channels | Shows | Movies | Series ]
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            TvSection.values().forEach { sec ->
                val isSelected = section == sec
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(34.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (isSelected) Color.White else Color.White.copy(alpha = 0.08f))
                        .clickable { section = sec },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = sec.label,
                        color = if (isSelected) Color.Black else Color.White,
                        fontSize = 13.sp,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                    )
                }
            }
        }

        // Search Bar
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            singleLine = true,
            placeholder = { Text("Search worldwide channels…", color = Color.White.copy(alpha = 0.5f), fontSize = 14.sp) },
            leadingIcon = {
                AirFlixIcon("search", size = 18.dp, color = Color.White.copy(alpha = 0.65f))
            },
            trailingIcon = if (query.isNotEmpty()) {
                {
                    IconButton(onClick = { query = "" }) {
                        Icon(painterResource(R.drawable.provider_close), "Clear search", tint = Color.White.copy(alpha = 0.7f), modifier = Modifier.size(16.dp))
                    }
                }
            } else null,
            shape = AirFlixCardShape,
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = AirFlixSurface,
                unfocusedContainerColor = AirFlixSurface,
                focusedBorderColor = Color.White.copy(alpha = 0.40f),
                unfocusedBorderColor = AirFlixEdge,
                focusedTextColor = Color.White,
                unfocusedTextColor = Color.White,
            ),
        )

        // Country Filter Chips Row
        if (countries.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // "All" chip
                CountryChip(
                    label = "All (${channels.size})",
                    selected = selectedCountry == ALL_COUNTRIES,
                    onClick = { selectedCountry = ALL_COUNTRIES },
                )

                // Popular countries chips
                POPULAR_COUNTRIES.forEach { popCountry ->
                    val count = countries.firstOrNull { it.key.equals(popCountry, ignoreCase = true) }?.value
                    if (count != null && count > 0) {
                        CountryChip(
                            label = popCountry,
                            selected = selectedCountry.equals(popCountry, ignoreCase = true),
                            onClick = { selectedCountry = popCountry },
                        )
                    }
                }

                // "More Countries" Button
                CountryChip(
                    label = if (selectedCountry != ALL_COUNTRIES && POPULAR_COUNTRIES.none { it.equals(selectedCountry, ignoreCase = true) })
                        "$selectedCountry ▾"
                    else "All Countries ▾",
                    selected = selectedCountry != ALL_COUNTRIES && POPULAR_COUNTRIES.none { it.equals(selectedCountry, ignoreCase = true) },
                    onClick = {
                        countrySearchQuery = ""
                        countryPickerOpen = true
                    },
                )
            }
        }

        if (loading && channels.isEmpty()) {
            IptvSkeletonLoading()
        } else if (failed) {
            LibraryEmptyState(
                R.drawable.ic_settings_wifi,
                "Couldn’t load TV channels",
                "Check your internet connection and try again.",
                Modifier.fillMaxSize(),
                action = { TextButton(onClick = { refresh++ }) { Text("Retry", color = Color.White) } },
            )
        } else if (section == TvSection.Channels) {
            if (visible.isEmpty()) {
                LibraryEmptyState(
                    R.drawable.provider_search,
                    "No channels found",
                    if (channels.isEmpty()) "The worldwide channel list is empty." else "Try searching for a different channel or country.",
                    Modifier.fillMaxSize(),
                )
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = if (selectedCountry == ALL_COUNTRIES) "Worldwide Channels" else selectedCountry,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                    )
                    Text(
                        text = "${visible.size} channels",
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White.copy(alpha = 0.5f),
                    )
                }

                LazyColumn(
                    Modifier
                        .fillMaxSize()
                        .springEdge(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 80.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(visible, key = { it.country + "|" + it.url }) { channel ->
                        ChannelCard(channel) { selectedChannel = channel }
                    }
                }
            }
        } else {
            // Programs view for Shows / Movies / Series
            if (categoryLoading && categoryPrograms.isEmpty()) {
                IptvSkeletonLoading()
            } else if (categoryPrograms.isEmpty()) {
                LibraryEmptyState(
                    R.drawable.provider_search,
                    "No ${section.label.lowercase()} airing right now",
                    "Try selecting a different country or refresh the schedule.",
                    Modifier.fillMaxSize(),
                )
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "Airing ${section.label}",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                    )
                    Text(
                        text = "${categoryPrograms.size} programs",
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White.copy(alpha = 0.5f),
                    )
                }

                LazyColumn(
                    Modifier
                        .fillMaxSize()
                        .springEdge(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 80.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(categoryPrograms, key = { it.id + it.title }) { program ->
                        TvProgramCard(program) {
                            val targetChannel = program.streamChannel ?: visible.firstOrNull {
                                it.name.contains(program.channelName, true)
                            } ?: visible.firstOrNull()
                            if (targetChannel != null) {
                                selectedChannel = targetChannel
                            }
                        }
                    }
                }
            }
        }
    }

    // Country Picker Apple-Style Dialog
    if (countryPickerOpen) {
        val filteredCountries = remember(countries, countrySearchQuery) {
            if (countrySearchQuery.isBlank()) countries
            else countries.filter { it.key.contains(countrySearchQuery.trim(), ignoreCase = true) }
        }
        AppleGlassDialog(
            title = "Select Country",
            onClose = { countryPickerOpen = false },
        ) {
            OutlinedTextField(
                value = countrySearchQuery,
                onValueChange = { countrySearchQuery = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                singleLine = true,
                placeholder = { Text("Filter countries…", color = Color.White.copy(alpha = 0.5f), fontSize = 13.5.sp) },
                shape = RoundedCornerShape(12.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = Color.White.copy(alpha = 0.08f),
                    unfocusedContainerColor = Color.White.copy(alpha = 0.05f),
                    focusedBorderColor = Color.White.copy(alpha = 0.35f),
                    unfocusedBorderColor = Color.White.copy(alpha = 0.15f),
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White,
                ),
            )

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 380.dp),
                contentPadding = PaddingValues(vertical = 4.dp),
            ) {
                item(key = ALL_COUNTRIES) {
                    CountryPickerRow(
                        country = ALL_COUNTRIES,
                        count = channels.size,
                        selected = selectedCountry == ALL_COUNTRIES,
                        onClick = {
                            selectedCountry = ALL_COUNTRIES
                            countryPickerOpen = false
                        },
                    )
                }
                items(filteredCountries, key = { it.key }) { entry ->
                    CountryPickerRow(
                        country = entry.key,
                        count = entry.value,
                        selected = selectedCountry == entry.key,
                        onClick = {
                            selectedCountry = entry.key
                            countryPickerOpen = false
                        },
                    )
                }
            }
        }
    }

    val currentChoices = remember(visible, channels, selectedChannel) {
        val channelList = if (selectedChannel != null) {
            val sameCountry = channels.filter { it.country.equals(selectedChannel?.country, ignoreCase = true) }
            if (sameCountry.size > 1) sameCountry else visible
        } else visible

        channelList.map { ch ->
            StreamTarget(
                title = ch.name,
                link = ch.url,
                type = "tv",
                group = ch.country,
                image = ch.logo,
                description = "Live TV · ${ch.country}",
                durationLabel = "LIVE",
                directMedia = Source(
                    label = ch.name,
                    url = ch.url,
                    headers = ch.headers,
                    type = if (ch.hls) "hls" else "",
                    resumeKey = "iptv:${ch.url}",
                    mediaTitle = ch.name,
                ),
            )
        }
    }

    val currentTarget = remember(selectedChannel) {
        selectedChannel?.let { ch ->
            StreamTarget(
                title = ch.name,
                link = ch.url,
                type = "tv",
                group = ch.country,
                image = ch.logo,
                description = "Live TV · ${ch.country}",
                durationLabel = "LIVE",
            )
        }
    }

    // Launch Unified Player
    selectedChannel?.let { channel ->
        NativePlayerDialog(
            source = Source(
                label = channel.name,
                url = channel.url,
                headers = channel.headers,
                type = if (channel.hls) "hls" else "",
                resumeKey = "iptv:${channel.url}",
                mediaTitle = channel.name,
            ),
            onClose = { selectedChannel = null },
            onSourceChange = { newSource ->
                val match = channels.firstOrNull { it.url == newSource.url }
                if (match != null) selectedChannel = match
            },
            title = channel.name,
            providerName = "Live TV · ${channel.country}",
            art = channel.logo,
            synopsis = "Live streaming broadcast from ${channel.country}.",
            choices = currentChoices,
            current = currentTarget,
            onSelect = { target ->
                val match = channels.firstOrNull { it.url == target.link }
                if (match != null) selectedChannel = match
            },
        )
    }
}

@Composable
private fun CountryChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val pillShape = RoundedCornerShape(50)
    Box(
        modifier = Modifier
            .clip(pillShape)
            .background(if (selected) Color.White else Color.White.copy(alpha = 0.08f))
            .border(
                0.6.dp,
                if (selected) Color.White else Color.White.copy(alpha = 0.15f),
                pillShape,
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = if (selected) Color.Black else Color.White,
            fontSize = 12.5.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
        )
    }
}

@Composable
private fun CountryPickerRow(
    country: String,
    count: Int,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = ripple(color = Color.White.copy(alpha = 0.2f)),
                onClick = onClick,
            )
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = country,
            color = if (selected) Color.White else Color.White.copy(alpha = 0.85f),
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            fontSize = 14.sp,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = "$count",
            color = Color.White.copy(alpha = 0.45f),
            fontSize = 12.5.sp,
        )
    }
}

@Composable
private fun ChannelCard(channel: IptvChannel, onPlay: () -> Unit) {
    Surface(
        onClick = onPlay,
        modifier = Modifier.fillMaxWidth(),
        color = AirFlixSurface,
        shape = AirFlixCardShape,
        border = BorderStroke(0.6.dp, AirFlixEdge),
    ) {
        Row(
            Modifier
                .heightIn(min = 76.dp)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // Channel Logo Thumbnail
            Box(
                Modifier
                    .size(56.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color.Black.copy(alpha = 0.45f))
                    .border(0.5.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center,
            ) {
                if (channel.logo.isNotBlank()) {
                    AsyncImage(
                        model = channel.logo,
                        contentDescription = channel.name,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(6.dp),
                        contentScale = ContentScale.Fit,
                    )
                } else {
                    AirFlixIcon("tv", size = 26.dp, color = Color.White.copy(alpha = 0.65f))
                }
            }

            // Channel Title & Badges
            Column(
                Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = channel.name,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.5.sp,
                    color = Color.White,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    // LIVE badge
                    LiveBadge()

                    // Country pill
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(Color.White.copy(alpha = 0.08f))
                            .padding(horizontal = 6.dp, vertical = 1.5.dp),
                    ) {
                        Text(
                            text = channel.country,
                            style = MaterialTheme.typography.labelSmall,
                            fontSize = 10.sp,
                            color = Color.White.copy(alpha = 0.70f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            // Play Icon Button
            Box(
                Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.12f))
                    .border(0.5.dp, Color.White.copy(alpha = 0.20f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(R.drawable.flow_play),
                    contentDescription = "Play ${channel.name}",
                    modifier = Modifier.size(16.dp),
                    tint = Color.White,
                )
            }
        }
    }
}

@Composable
private fun TvProgramCard(
    program: TvProgram,
    onClick: () -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        color = AirFlixSurface,
        shape = AirFlixCardShape,
        border = BorderStroke(0.6.dp, AirFlixEdge),
    ) {
        Row(
            Modifier
                .heightIn(min = 82.dp)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // Program Image or Channel Logo
            Box(
                Modifier
                    .size(width = 64.dp, height = 74.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color.Black.copy(alpha = 0.45f))
                    .border(0.5.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center,
            ) {
                if (!program.image.isNullOrBlank()) {
                    AsyncImage(
                        model = program.image,
                        contentDescription = program.title,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop,
                    )
                } else if (program.streamChannel?.logo?.isNotBlank() == true) {
                    AsyncImage(
                        model = program.streamChannel.logo,
                        contentDescription = program.channelName,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(6.dp),
                        contentScale = ContentScale.Fit,
                    )
                } else {
                    AirFlixIcon("tv", size = 26.dp, color = Color.White.copy(alpha = 0.65f))
                }
            }

            // Details
            Column(
                Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = program.title,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.5.sp,
                    color = Color.White,
                )

                // Channel name and Time
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    LiveBadge()

                    Text(
                        text = program.channelName,
                        style = MaterialTheme.typography.labelSmall,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        color = Color.White.copy(alpha = 0.85f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )

                    val timeRange = program.formattedTimeRange()
                    if (timeRange.isNotBlank()) {
                        Text(
                            text = timeRange,
                            style = MaterialTheme.typography.labelSmall,
                            fontSize = 10.sp,
                            color = Color.White.copy(alpha = 0.50f),
                            maxLines = 1,
                        )
                    }
                }

                if (program.categories.isNotEmpty()) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        program.categories.take(2).forEach { cat ->
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(Color.White.copy(alpha = 0.08f))
                                    .padding(horizontal = 5.dp, vertical = 1.5.dp),
                            ) {
                                Text(
                                    text = cat.replaceFirstChar { it.uppercase() },
                                    style = MaterialTheme.typography.labelSmall,
                                    fontSize = 9.5.sp,
                                    color = Color.White.copy(alpha = 0.70f),
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }

                // Air progress
                val progress = program.progressFraction()
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.5.dp)
                        .clip(RoundedCornerShape(1.dp)),
                    color = Color(0xFF0A84FF),
                    trackColor = Color.White.copy(alpha = 0.10f),
                )
            }

            // Play Icon Button
            Box(
                Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.12f))
                    .border(0.5.dp, Color.White.copy(alpha = 0.20f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(R.drawable.flow_play),
                    contentDescription = "Watch on ${program.channelName}",
                    modifier = Modifier.size(16.dp),
                    tint = Color.White,
                )
            }
        }
    }
}

@Composable
private fun LiveBadge() {
    val infiniteTransition = rememberInfiniteTransition(label = "live_pulse")
    val alpha by infiniteTransition.animateFloat(
        initialValue = 0.4f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(800, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "live_alpha",
    )
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier
            .clip(RoundedCornerShape(4.dp))
            .background(Color(0xFFE50914).copy(alpha = 0.16f))
            .border(0.5.dp, Color(0xFFE50914).copy(alpha = 0.40f), RoundedCornerShape(4.dp))
            .padding(horizontal = 6.dp, vertical = 1.5.dp),
    ) {
        Box(
            Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(Color(0xFFE50914).copy(alpha = alpha)),
        )
        Text(
            text = "LIVE",
            color = Color(0xFFFF5252),
            fontSize = 9.5.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.5.sp,
        )
    }
}

@Composable
private fun IptvSkeletonLoading() {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Shimmer chips row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            AirFlixShimmer(Modifier.size(68.dp, 32.dp), radius = 16.dp)
            AirFlixShimmer(Modifier.size(76.dp, 32.dp), radius = 16.dp)
            AirFlixShimmer(Modifier.size(92.dp, 32.dp), radius = 16.dp)
            AirFlixShimmer(Modifier.size(80.dp, 32.dp), radius = 16.dp)
            AirFlixShimmer(Modifier.size(74.dp, 32.dp), radius = 16.dp)
        }

        // Shimmer header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AirFlixShimmer(Modifier.size(150.dp, 20.dp), radius = 6.dp)
            AirFlixShimmer(Modifier.size(70.dp, 16.dp), radius = 4.dp)
        }

        // Shimmer channel cards
        repeat(7) {
            ChannelCardSkeleton()
        }
    }
}

@Composable
private fun ChannelCardSkeleton() {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = AirFlixSurface,
        shape = AirFlixCardShape,
        border = BorderStroke(0.6.dp, AirFlixEdge),
    ) {
        Row(
            Modifier
                .heightIn(min = 76.dp)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // Logo skeleton
            AirFlixShimmer(
                Modifier.size(56.dp),
                radius = 12.dp,
            )

            // Text lines skeleton
            Column(
                Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                AirFlixShimmer(
                    Modifier.fillMaxWidth(0.60f).height(16.dp),
                    radius = 4.dp,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    AirFlixShimmer(Modifier.size(38.dp, 14.dp), radius = 4.dp)
                    AirFlixShimmer(Modifier.size(60.dp, 14.dp), radius = 4.dp)
                }
            }

            // Play button skeleton
            AirFlixShimmer(
                Modifier.size(38.dp),
                radius = 19.dp,
            )
        }
    }
}
