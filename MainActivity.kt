package com.mike.cargaturbo

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AcUnit
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Power
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Thermostat
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat

val BgDeep = Color(0xFF0D0F12)
val CardDark = Color(0xFF171B21)
val CardElevated = Color(0xFF1F242D)
val MintAccent = Color(0xFF4ADE80)
val MintDim = Color(0x224ADE80)
val AmethystAccent = Color(0xFFA78BFA)
val AmethystDim = Color(0x22A78BFA)
val AmberWarn = Color(0xFFFBBF24)
val AmberDim = Color(0x22FBBF24)
val TextPrimary = Color(0xFFF1F5F9)
val TextSecondary = Color(0xFF94A3B8)

class MainActivity : ComponentActivity() {

    private var usageGrantedState = mutableStateOf(false)

    private val notifPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }

        val serviceIntent = Intent(this, ChargingMonitorService::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(serviceIntent)
        } else {
            startService(serviceIntent)
        }

        usageGrantedState.value = NativeRamOptimizer.hasUsageStatsPermission(this)

        setContent {
            CargaTurboApp(
                usageAccessGranted = usageGrantedState.value,
                onRequestUsageAccess = {
                    NativeRamOptimizer.openUsageAccessSettings(this)
                }
            )
        }
    }

    override fun onResume() {
        super.onResume()
        usageGrantedState.value = NativeRamOptimizer.hasUsageStatsPermission(this)
    }
}

@Composable
fun CargaTurboApp(
    usageAccessGranted: Boolean,
    onRequestUsageAccess: () -> Unit
) {
    val context = LocalContext.current
    val prefs = remember { PrefsRepository(context) }
    val telemetry by TelemetryBus.state.collectAsState()

    var selectedTab by remember { mutableIntStateOf(0) }
    var autoHibernate by remember { mutableStateOf(prefs.autoHibernateEnabled) }
    var appsList by remember { mutableStateOf<List<AppItemInfo>>(emptyList()) }

    LaunchedEffect(Unit) {
        appsList = AppClassifier.scanInstalledApps(context, prefs.getOverrides())
    }

    Scaffold(
        containerColor = BgDeep,
        topBar = {
            TopHeaderBar(
                usageAccessGranted = usageAccessGranted,
                onRequestUsageAccess = onRequestUsageAccess
            )
        },
        bottomBar = {
            BottomRoundedNav(
                selectedTab = selectedTab,
                onSelectTab = {
                    selectedTab = it
                    if (it == 1) {
                        appsList = AppClassifier.scanInstalledApps(context, prefs.getOverrides())
                    }
                }
            )
        }
    ) { paddingValues ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
        ) {
            if (selectedTab == 0) {
                DashboardTab(
                    telemetry = telemetry,
                    autoHibernate = autoHibernate,
                    onToggleAuto = { enabled ->
                        autoHibernate = enabled
                        prefs.autoHibernateEnabled = enabled
                    },
                    onOptimizeNow = {
                        val intent = Intent(context, ChargingMonitorService::class.java).apply {
                            action = ChargingMonitorService.ACTION_HIBERNATE_NOW
                        }
                        context.startService(intent)
                    }
                )
            } else {
                ExclusionsTab(
                    apps = appsList,
                    onToggleApp = { app, newProtected ->
                        if (!app.isLockedSystemOrBank) {
                            prefs.setAppProtected(app.packageName, newProtected)
                            appsList = AppClassifier.scanInstalledApps(context, prefs.getOverrides())
                        }
                    }
                )
            }
        }
    }
}

@Composable
fun TopHeaderBar(
    usageAccessGranted: Boolean,
    onRequestUsageAccess: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 20.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.Bolt,
                    contentDescription = null,
                    tint = MintAccent,
                    modifier = Modifier.size(24.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "CargaTurbo",
                    color = TextPrimary,
                    fontSize = 21.sp,
                    fontWeight = FontWeight.Bold
                )
            }
            Text(
                text = "creador: Mike 🐻",
                color = AmethystAccent,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(start = 4.dp, top = 2.dp)
            )
        }

        // Píldora superior de estado nativo (cero Shizuku, cero alertas en bancos)
        val pillBg = if (usageAccessGranted) AmethystDim else AmberDim
        val pillColor = if (usageAccessGranted) AmethystAccent else AmberWarn
        Surface(
            shape = CircleShape,
            color = pillBg,
            border = BorderStroke(1.dp, pillColor.copy(alpha = 0.45f)),
            modifier = Modifier.clickable { onRequestUsageAccess() }
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(pillColor)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (usageAccessGranted) "Motor Nativo" else "Acceso Uso",
                    color = pillColor,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

@Composable
fun DashboardTab(
    telemetry: LiveTelemetry,
    autoHibernate: Boolean,
    onToggleAuto: (Boolean) -> Unit,
    onOptimizeNow: () -> Unit
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        contentPadding = PaddingValues(bottom = 24.dp)
    ) {
        item {
            AnimatedVisibility(visible = !telemetry.isCharging && telemetry.lastSummary != null) {
                telemetry.lastSummary?.let { summary ->
                    Surface(
                        shape = RoundedCornerShape(22.dp),
                        color = MintDim,
                        border = BorderStroke(1.dp, MintAccent.copy(alpha = 0.35f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = MintAccent
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = "Última sesión: +${summary.gainedPercent}% en ${summary.durationMinutes} min · ${summary.optimizedCount} apps optimizadas",
                                color = TextPrimary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }
            }
        }

        item {
            EnergyHeroCard(telemetry = telemetry)
        }

        item {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = CardDark,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Optimización Automática",
                                color = TextPrimary,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Libera RAM en silencio al conectar el cargador",
                                color = TextSecondary,
                                fontSize = 12.sp
                            )
                        }
                        Switch(
                            checked = autoHibernate,
                            onCheckedChange = onToggleAuto,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = BgDeep,
                                checkedTrackColor = MintAccent,
                                uncheckedThumbColor = TextSecondary,
                                uncheckedTrackColor = CardElevated
                            )
                        )
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    Button(
                        onClick = onOptimizeNow,
                        shape = RoundedCornerShape(18.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = AmethystAccent,
                            contentColor = BgDeep
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AcUnit,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Liberar RAM e Hibernar Ahora",
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp
                        )
                    }
                }
            }
        }

        item {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = CardDark,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Actividad Silenciosa en Vivo",
                            color = TextPrimary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Surface(
                            shape = CircleShape,
                            color = AmethystDim
                        ) {
                            Text(
                                text = "${telemetry.optimizedNow.size} limpiadas",
                                color = AmethystAccent,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    if (telemetry.optimizedNow.isEmpty()) {
                        Text(
                            text = if (telemetry.isCharging)
                                "Optimizando procesos secundarios en silencio... Bancos, sistema, WhatsApp y Facebook están blindados."
                            else
                                "Conecta el cable del cargador o pulsa 'Liberar RAM e Hibernar Ahora'. Cero alertas bancarias.",
                            color = TextSecondary,
                            fontSize = 13.sp,
                            lineHeight = 18.sp
                        )
                    } else {
                        telemetry.optimizedNow.takeLast(8).reversed().forEach { app ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 6.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.AcUnit,
                                        contentDescription = null,
                                        tint = MintAccent,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = app.appName,
                                        color = TextPrimary,
                                        fontSize = 13.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Text(
                                    text = "RAM Liberada",
                                    color = MintAccent,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun EnergyHeroCard(telemetry: LiveTelemetry) {
    val activeColor = if (telemetry.isCharging) MintAccent else AmethystAccent
    val animatedProgress by animateFloatAsState(
        targetValue = (telemetry.batteryLevel.coerceIn(0, 100)) / 100f,
        animationSpec = tween(durationMillis = 800, easing = FastOutSlowInEasing),
        label = "battery_progress"
    )

    val infiniteTransition = rememberInfiniteTransition(label = "pulse")
    val pulseAlpha by infiniteTransition.animateFloat(
        initialValue = 0.25f,
        targetValue = 0.85f,
        animationSpec = infiniteRepeatable(
            animation = tween(1200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse_alpha"
    )

    Surface(
        shape = RoundedCornerShape(28.dp),
        color = CardDark,
        border = BorderStroke(
            width = 1.dp,
            color = if (telemetry.isCharging) MintAccent.copy(alpha = 0.4f) else Color.White.copy(alpha = 0.06f)
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(22.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Surface(
                shape = CircleShape,
                color = if (telemetry.isCharging) MintDim else CardElevated
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = if (telemetry.isCharging) Icons.Rounded.Bolt else Icons.Rounded.Power,
                        contentDescription = null,
                        tint = activeColor,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (telemetry.isCharging) "MODO PRIORIDAD DE CARGA ACTIVO" else "ESPERANDO CONEXIÓN DE CARGADOR",
                        color = activeColor,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.size(175.dp)
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val strokeWidth = 14.dp.toPx()
                    val diameter = size.minDimension - strokeWidth
                    val topLeft = Offset(strokeWidth / 2f, strokeWidth / 2f)

                    drawArc(
                        color = CardElevated,
                        startAngle = -90f,
                        sweepAngle = 360f,
                        useCenter = false,
                        topLeft = topLeft,
                        size = Size(diameter, diameter),
                        style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
                    )

                    drawArc(
                        brush = Brush.sweepGradient(
                            listOf(
                                activeColor.copy(alpha = if (telemetry.isCharging) pulseAlpha else 0.9f),
                                activeColor
                            )
                        ),
                        startAngle = -90f,
                        sweepAngle = 360f * animatedProgress,
                        useCenter = false,
                        topLeft = topLeft,
                        size = Size(diameter, diameter),
                        style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
                    )
                }

                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = "${telemetry.batteryLevel}%",
                        color = TextPrimary,
                        fontSize = 38.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                    Text(
                        text = if (telemetry.isCharging) "Optimizando..." else "En reposo",
                        color = TextSecondary,
                        fontSize = 12.sp
                    )
                }
            }

            Spacer(modifier = Modifier.height(22.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                MetricPill(
                    modifier = Modifier.weight(1f),
                    icon = Icons.Rounded.Bolt,
                    label = "Corriente",
                    value = if (telemetry.isCharging) "+${telemetry.currentMa} mA" else "0 mA",
                    accent = MintAccent
                )
                MetricPill(
                    modifier = Modifier.weight(1f),
                    icon = Icons.Rounded.Thermostat,
                    label = "Temp.",
                    value = String.format("%.1f °C", telemetry.temperatureCelsius),
                    accent = AmethystAccent
                )
                MetricPill(
                    modifier = Modifier.weight(1f),
                    icon = Icons.Rounded.Memory,
                    label = "RAM Libre",
                    value = "${telemetry.availableRamMb} MB",
                    accent = MintAccent
                )
            }
        }
    }
}

@Composable
fun MetricPill(
    modifier: Modifier = Modifier,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    value: String,
    accent: Color
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = CardElevated,
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(vertical = 12.dp, horizontal = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = value,
                color = TextPrimary,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = label,
                color = TextSecondary,
                fontSize = 11.sp
            )
        }
    }
}

@Composable
fun ExclusionsTab(
    apps: List<AppItemInfo>,
    onToggleApp: (AppItemInfo, Boolean) -> Unit
) {
    var query by remember { mutableStateOf("") }
    var filterIndex by remember { mutableIntStateOf(0) }
    val filters = listOf("Todas", "Protegidas", "Se optimizarán")

    val filteredApps = remember(apps, query, filterIndex) {
        apps.filter { app ->
            val matchesQuery = app.appName.contains(query, ignoreCase = true) ||
                    app.packageName.contains(query, ignoreCase = true)
            val matchesFilter = when (filterIndex) {
                1 -> app.isProtected
                2 -> !app.isProtected
                else -> true
            }
            matchesQuery && matchesFilter
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp)
    ) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text("Buscar aplicación...", color = TextSecondary) },
            leadingIcon = {
                Icon(Icons.Rounded.Search, contentDescription = null, tint = AmethystAccent)
            },
            singleLine = true,
            shape = CircleShape,
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = CardDark,
                unfocusedContainerColor = CardDark,
                focusedBorderColor = AmethystAccent,
                unfocusedBorderColor = Color.White.copy(alpha = 0.08f),
                focusedTextColor = TextPrimary,
                unfocusedTextColor = TextPrimary
            ),
            modifier = Modifier.fillMaxWidth()
        )

        Spacer(modifier = Modifier.height(12.dp))

        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(filters.size) { index ->
                val selected = filterIndex == index
                Surface(
                    shape = CircleShape,
                    color = if (selected) AmethystAccent else CardDark,
                    modifier = Modifier.clickable { filterIndex = index }
                ) {
                    Text(
                        text = filters[index],
                        color = if (selected) BgDeep else TextSecondary,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        Surface(
            shape = RoundedCornerShape(16.dp),
            color = AmethystDim,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Rounded.Security,
                    contentDescription = null,
                    tint = AmethystAccent,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Bancos, sistema, Wi-Fi, datos, llamadas, SMS, WhatsApp y Facebook están protegidos. Sin alertas bancarias.",
                    color = TextPrimary,
                    fontSize = 11.sp,
                    lineHeight = 15.sp
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(bottom = 24.dp)
        ) {
            items(filteredApps.size, key = { filteredApps[it].packageName }) { idx ->
                val app = filteredApps[idx]
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = CardDark,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = app.appName,
                                    color = TextPrimary,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (app.isLockedSystemOrBank) {
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Icon(
                                        imageVector = Icons.Rounded.Lock,
                                        contentDescription = "Bloqueado por seguridad",
                                        tint = AmethystAccent,
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                            }
                            Text(
                                text = when {
                                    app.category == AppCategory.BANK -> "Banco · Blindado por seguridad"
                                    app.isProtected -> "Excluida · No se tocará"
                                    else -> "Se liberará RAM al cargar"
                                },
                                color = if (app.isProtected) AmethystAccent else TextSecondary,
                                fontSize = 12.sp
                            )
                        }

                        Switch(
                            checked = app.isProtected,
                            enabled = !app.isLockedSystemOrBank,
                            onCheckedChange = { checked -> onToggleApp(app, checked) },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = BgDeep,
                                checkedTrackColor = AmethystAccent,
                                disabledCheckedThumbColor = BgDeep,
                                disabledCheckedTrackColor = AmethystAccent.copy(alpha = 0.65f),
                                uncheckedThumbColor = TextSecondary,
                                uncheckedTrackColor = CardElevated
                            )
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun BottomRoundedNav(
    selectedTab: Int,
    onSelectTab: (Int) -> Unit
) {
    Surface(
        color = CardDark,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                NavPillItem(
                    selected = selectedTab == 0,
                    icon = Icons.Rounded.Bolt,
                    label = "Panel",
                    activeColor = MintAccent,
                    onClick = { onSelectTab(0) }
                )
                NavPillItem(
                    selected = selectedTab == 1,
                    icon = Icons.Rounded.Shield,
                    label = "Exclusiones",
                    activeColor = AmethystAccent,
                    onClick = { onSelectTab(1) }
                )
            }
        }
    }
}

@Composable
fun NavPillItem(
    selected: Boolean,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    activeColor: Color,
    onClick: () -> Unit
) {
    Surface(
        shape = CircleShape,
        color = if (selected) activeColor.copy(alpha = 0.16f) else Color.Transparent,
        modifier = Modifier.clickable { onClick() }
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 22.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (selected) activeColor else TextSecondary,
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = label,
                color = if (selected) activeColor else TextSecondary,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                fontSize = 14.sp
            )
        }
    }
}
