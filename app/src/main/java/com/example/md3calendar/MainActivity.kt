package com.example.md3calendar

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.Circle
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.Month
import java.time.MonthDay
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.time.temporal.WeekFields
import java.util.Locale
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

object TimeFeedback {
    private val audioScope = CoroutineScope(Dispatchers.Default)

    private fun getVibrator(context: Context): Vibrator? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
            vm?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
    }

    private fun playSmoothSineTone(
        frequenciesHz: List<Double>,
        noteDurationMs: Int,
        volume: Float = 0.28f
    ) {
        audioScope.launch {
            runCatching {
                val sampleRate = 24000
                val samplesPerNote = (sampleRate * noteDurationMs) / 1000
                val totalSamples = samplesPerNote * frequenciesHz.size
                val buffer = ShortArray(totalSamples)

                frequenciesHz.forEachIndexed { noteIndex, freq ->
                    val offset = noteIndex * samplesPerNote
                    for (i in 0 until samplesPerNote) {
                        val t = i.toDouble() / sampleRate
                        val progress = i.toDouble() / samplesPerNote
                        val attack = if (progress < 0.15) {
                            0.5 * (1.0 - kotlin.math.cos(PI * (progress / 0.15)))
                        } else 1.0
                        val decay = exp(-3.8 * progress)
                        val envelope = attack * decay

                        val wave = sin(2.0 * PI * freq * t) + 0.22 * sin(2.0 * PI * (freq * 2.0) * t)
                        val sample = (wave * envelope * volume * Short.MAX_VALUE)
                            .toInt()
                            .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                        buffer[offset + i] = sample.toShort()
                    }
                }

                val track = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(sampleRate)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(buffer.size * 2)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build()

                track.write(buffer, 0, buffer.size)
                track.play()
                delay((noteDurationMs * frequenciesHz.size + 40).toLong())
                track.release()
            }
        }
    }

    fun playTimeDialFeedback(context: Context, enabled: Boolean) {
        if (!enabled) return
        val vibrator = getVibrator(context)
        if (vibrator?.hasVibrator() == true) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator.vibrate(VibrationEffect.createOneShot(36L, 215))
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(36L)
            }
        }
        playSmoothSineTone(frequenciesHz = listOf(480.0), noteDurationMs = 45, volume = 0.22f)
    }

    fun playTimerSetFeedback(context: Context, enabled: Boolean) {
        if (!enabled) return
        val vibrator = getVibrator(context)
        if (vibrator?.hasVibrator() == true) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val timings = longArrayOf(0L, 55L, 45L, 40L)
                val amplitudes = intArrayOf(0, 255, 0, 220)
                vibrator.vibrate(VibrationEffect.createWaveform(timings, amplitudes, -1))
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(longArrayOf(0L, 55L, 45L, 40L), -1)
            }
        }
        playSmoothSineTone(frequenciesHz = listOf(587.33, 880.0), noteDurationMs = 85, volume = 0.30f)
    }
}

/**
 * Multi-color Google "G" vector emblem drawn cleanly on Canvas
 */
@Composable
fun GoogleGLogo(modifier: Modifier = Modifier) {
    val googleBlue = Color(0xFF4285F4)
    val googleRed = Color(0xFFEA4335)
    val googleYellow = Color(0xFFFBBC05)
    val googleGreen = Color(0xFF34A853)

    Canvas(modifier = modifier) {
        val strokeWidth = size.minDimension * 0.20f
        val diameter = size.minDimension - strokeWidth
        val topLeft = Offset(strokeWidth / 2f, strokeWidth / 2f)
        val arcSize = Size(diameter, diameter)

        // Top Red arc
        drawArc(
            color = googleRed,
            startAngle = -145f,
            sweepAngle = 100f,
            useCenter = false,
            topLeft = topLeft,
            size = arcSize,
            style = Stroke(width = strokeWidth, cap = StrokeCap.Butt)
        )
        // Left Yellow arc
        drawArc(
            color = googleYellow,
            startAngle = 145f,
            sweepAngle = 70f,
            useCenter = false,
            topLeft = topLeft,
            size = arcSize,
            style = Stroke(width = strokeWidth, cap = StrokeCap.Butt)
        )
        // Bottom Green arc
        drawArc(
            color = googleGreen,
            startAngle = 45f,
            sweepAngle = 100f,
            useCenter = false,
            topLeft = topLeft,
            size = arcSize,
            style = Stroke(width = strokeWidth, cap = StrokeCap.Butt)
        )
        // Right Blue arc
        drawArc(
            color = googleBlue,
            startAngle = -5f,
            sweepAngle = 52f,
            useCenter = false,
            topLeft = topLeft,
            size = arcSize,
            style = Stroke(width = strokeWidth, cap = StrokeCap.Butt)
        )
        // Horizontal Blue bar of the 'G'
        val centerY = size.height / 2f
        drawLine(
            color = googleBlue,
            start = Offset(size.width * 0.50f, centerY),
            end = Offset(size.width - strokeWidth * 0.5f, centerY),
            strokeWidth = strokeWidth,
            cap = StrokeCap.Butt
        )
    }
}

/**
 * Official Google-style Account Avatar:
 * Shows custom user photo (if picked) or crisp multi-color Google "G" emblem inside a 4-color Google ring.
 */
@Composable
fun GoogleAccountAvatar(
    accountEmail: String,
    customPhotoPath: String?,
    size: Dp = 42.dp,
    showCornerBadge: Boolean = true
) {
    val googleRingBrush = remember {
        Brush.sweepGradient(
            listOf(
                Color(0xFFEA4335),
                Color(0xFF4285F4),
                Color(0xFF34A853),
                Color(0xFFFBBC05),
                Color(0xFFEA4335)
            )
        )
    }

    val bitmap = remember(customPhotoPath) {
        if (!customPhotoPath.isNullOrBlank() && File(customPhotoPath).exists()) {
            runCatching { BitmapFactory.decodeFile(customPhotoPath) }.getOrNull()
        } else null
    }

    Box(
        modifier = Modifier.size(size),
        contentAlignment = Alignment.Center
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxSize()
                .border(width = 2.dp, brush = googleRingBrush, shape = CircleShape)
                .padding(3.dp)
                .clip(CircleShape)
                .background(Color.White)
        ) {
            if (bitmap != null) {
                Image(
                    bitmap = bitmap.asImageBitmap(),
                    contentDescription = "Google Profile Photo",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                GoogleGLogo(
                    modifier = Modifier.size(size * 0.56f)
                )
            }
        }

        if (showCornerBadge && bitmap != null) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .size(16.dp)
                    .clip(CircleShape)
                    .background(Color.White)
                    .border(1.dp, Color(0xFFE0E0E0), CircleShape)
                    .padding(2.dp)
            ) {
                GoogleGLogo(modifier = Modifier.fillMaxSize())
            }
        }
    }
}

enum class CalendarLayer(val key: String, val label: String, val defaultColor: Color, val isMoreSection: Boolean = false) {
    MY_CALENDAR("my_calendar", "My calendar", Color(0xFF4CAF50)),
    TASKS("tasks", "Tasks", Color(0xFF5C85D6)),
    FAMILY("family", "Family", Color(0xFFFBC02D)),
    BIRTHDAYS("birthdays", "Birthdays", Color(0xFF43A047), isMoreSection = true),
    HOLIDAYS("holidays", "Holidays", Color(0xFF26A69A), isMoreSection = true)
}

enum class CalendarViewMode(val label: String, val icon: ImageVector) {
    SCHEDULE("Schedule", Icons.Default.ViewAgenda),
    DAY("Day", Icons.Default.ViewDay),
    THREE_DAYS("3 days", Icons.Default.ViewColumn),
    WEEK("Week", Icons.Default.DateRange),
    MONTH("Month", Icons.Default.CalendarViewMonth)
}

enum class AppThemeMode(val label: String) {
    SYSTEM("System default"),
    LIGHT("Light"),
    DARK("Dark")
}

enum class HolidaySymbol(
    val icon: ImageVector,
    val accentColor: Color
) {
    WHEAT_HARVEST(Icons.Default.Eco, Color(0xFF2E7D32)),
    PATRIOTIC_FLAG(Icons.Default.Flag, Color(0xFFE65100)),
    FESTIVE_DIYA(Icons.Default.LocalFireDepartment, Color(0xFFEF6C00)),
    CHRISTMAS_STAR(Icons.Default.AutoAwesome, Color(0xFFB71C1C)),
    HERITAGE_EMBLEM(Icons.Default.WorkspacePremium, Color(0xFF6A1B9A)),
    NEW_YEAR_SPARK(Icons.Default.Celebration, Color(0xFF00838F))
}

data class HolidayInfo(
    val title: String,
    val type: String,
    val importance: String,
    val tradition: String,
    val symbol: HolidaySymbol
)

object HolidayRepository {
    private val fixedHolidays: Map<MonthDay, HolidayInfo> = mapOf(
        MonthDay.of(1, 1) to HolidayInfo(
            title = "New Year's Day",
            type = "Public Holiday",
            importance = "Marks the beginning of the Gregorian calendar year and a fresh start across global institutions and communities.",
            tradition = "Celebrated with midnight greetings, family gatherings, and annual resolutions.",
            symbol = HolidaySymbol.NEW_YEAR_SPARK
        ),
        MonthDay.of(1, 14) to HolidayInfo(
            title = "Makar Sankranti / Suggi",
            type = "Harvest Festival",
            importance = "Marks the sun's transition into Capricorn (Uttarayana), signaling longer days and the winter crop harvest in Karnataka.",
            tradition = "Exchanging Ellu-Bella (sesame & jaggery), sugarcane, and colorful kite flying.",
            symbol = HolidaySymbol.WHEAT_HARVEST
        ),
        MonthDay.of(1, 26) to HolidayInfo(
            title = "Republic Day",
            type = "National Holiday",
            importance = "Commemorates January 26, 1950, when the Constitution of India came into effect, establishing India as a sovereign democratic republic.",
            tradition = "Flag hoisting ceremonies, constitutional tributes, and the Kartavya Path parade.",
            symbol = HolidaySymbol.PATRIOTIC_FLAG
        ),
        MonthDay.of(4, 14) to HolidayInfo(
            title = "Dr. B. R. Ambedkar Jayanti",
            type = "National Observance",
            importance = "Honors the birth anniversary of Dr. Bhimrao Ramji Ambedkar, chief architect of the Indian Constitution and social reformer.",
            tradition = "Public lectures, floral tributes, and readings on constitutional rights and justice.",
            symbol = HolidaySymbol.HERITAGE_EMBLEM
        ),
        MonthDay.of(5, 1) to HolidayInfo(
            title = "May Day / Workers' Day",
            type = "State & Public Holiday",
            importance = "Recognizes the historical struggles and achievements of workers and the labor movement worldwide.",
            tradition = "Community rallies, labor welfare programs, and public solidarity events.",
            symbol = HolidaySymbol.HERITAGE_EMBLEM
        ),
        MonthDay.of(8, 15) to HolidayInfo(
            title = "Independence Day",
            type = "National Holiday",
            importance = "Celebrates India's independence from British colonial rule on August 15, 1947, honoring the sacrifices of freedom fighters.",
            tradition = "Tricolor flag hoisting, patriotic songs, and civic celebrations.",
            symbol = HolidaySymbol.PATRIOTIC_FLAG
        ),
        MonthDay.of(10, 2) to HolidayInfo(
            title = "Gandhi Jayanti",
            type = "National Holiday",
            importance = "Marks the birth anniversary of Mahatma Gandhi and is observed globally by the UN as the International Day of Non-Violence.",
            tradition = "Prayer meetings, cleanliness drives (Swachhata), and tributes to Ahimsa.",
            symbol = HolidaySymbol.PATRIOTIC_FLAG
        ),
        MonthDay.of(11, 1) to HolidayInfo(
            title = "Kannada Rajyotsava",
            type = "Karnataka State Holiday",
            importance = "Celebrates the formation of Karnataka on November 1, 1956, uniting all Kannada-speaking regions into a single state.",
            tradition = "Hoisting the red-and-yellow Kannada flag, cultural processions, and Rajyotsava awards.",
            symbol = HolidaySymbol.HERITAGE_EMBLEM
        ),
        MonthDay.of(12, 25) to HolidayInfo(
            title = "Christmas Day",
            type = "National Holiday",
            importance = "Celebrates the birth of Jesus Christ, symbolizing peace, compassion, charity, and goodwill toward all.",
            tradition = "Midnight church services, illuminated stars, carols, and festive family meals.",
            symbol = HolidaySymbol.CHRISTMAS_STAR
        )
    )

    private val movableHolidays: Map<LocalDate, HolidayInfo> = mapOf(
        LocalDate.of(2026, 12, 23) to HolidayInfo(
            title = "Kisan Diwas (Farmers' Day)",
            type = "Special Observance",
            importance = "Honors the backbone of India's agricultural economy and marks the birth anniversary of farmer leader and former PM Chaudhary Charan Singh.",
            tradition = "Agricultural exhibitions, farmer workshops, and rural innovation awards.",
            symbol = HolidaySymbol.WHEAT_HARVEST
        ),
        LocalDate.of(2027, 2, 15) to HolidayInfo(
            title = "Maha Shivaratri",
            type = "Festival Holiday",
            importance = "The Great Night of Lord Shiva, symbolizing overcoming darkness and ignorance through inner stillness and devotion.",
            tradition = "Night-long vigil (Jagaran), fasting, Bilva leaf offerings, and temple chants.",
            symbol = HolidaySymbol.FESTIVE_DIYA
        ),
        LocalDate.of(2027, 3, 22) to HolidayInfo(
            title = "Holi",
            type = "Festival Holiday",
            importance = "The vibrant spring festival celebrating the arrival of spring, renewal of relationships, and the triumph of devotion over evil.",
            tradition = "Holika Dahan bonfire followed by playing with natural gulal colors and sweets.",
            symbol = HolidaySymbol.NEW_YEAR_SPARK
        ),
        LocalDate.of(2027, 4, 8) to HolidayInfo(
            title = "Ugadi (Chandramana Ugadi)",
            type = "Karnataka State Holiday",
            importance = "Marks the beginning of the new lunisolar calendar year in Karnataka, Andhra Pradesh, and Telangana.",
            tradition = "Tasting Bevu-Bella (neem & jaggery) to embrace both joys and sorrows equally.",
            symbol = HolidaySymbol.HERITAGE_EMBLEM
        ),
        LocalDate.of(2027, 5, 9) to HolidayInfo(
            title = "Basava Jayanti",
            type = "Karnataka State Holiday",
            importance = "Celebrates the birth of 12th-century philosopher-statesman Vishwaguru Basavanna, pioneer of Kayaka (dignity of labor) and Anubhava Mantapa.",
            tradition = "Vachana recitations, community meals (Dasoha), and social harmony dialogues.",
            symbol = HolidaySymbol.HERITAGE_EMBLEM
        ),
        LocalDate.of(2027, 9, 4) to HolidayInfo(
            title = "Ganesh Chaturthi",
            type = "Festival Holiday",
            importance = "Celebrates the birth of Lord Ganesha, revered as the remover of obstacles and patron of wisdom, arts, and new beginnings.",
            tradition = "Installing clay Ganesha idols, offering Modak/Kadubu, and community cultural programs.",
            symbol = HolidaySymbol.FESTIVE_DIYA
        ),
        LocalDate.of(2027, 10, 10) to HolidayInfo(
            title = "Vijayadashami (Dasara)",
            type = "State & National Holiday",
            importance = "Celebrates the triumph of Goddess Chamundeshwari over Mahishasura and Dharma over Adharma; celebrated as Karnataka's Nada Habba.",
            tradition = "Mysuru Jamboo Savari procession, Ayudha Puja, and exchanging Banni leaves.",
            symbol = HolidaySymbol.HERITAGE_EMBLEM
        ),
        LocalDate.of(2027, 10, 29) to HolidayInfo(
            title = "Naraka Chaturdashi / Deepavali",
            type = "National Festival Holiday",
            importance = "The Festival of Lights celebrating the victory of light over darkness, knowledge over ignorance, and hope over despair.",
            tradition = "Lighting clay diyas, rangoli art, oil baths, and sharing festive sweets.",
            symbol = HolidaySymbol.FESTIVE_DIYA
        )
    )

    fun getHoliday(date: LocalDate): HolidayInfo? {
        return movableHolidays[date] ?: fixedHolidays[MonthDay.from(date)]
    }
}

data class KannadaHolidayText(
    val title: String,
    val type: String,
    val importance: String,
    val tradition: String
)

object KannadaCalendarHelper {
    private val kannadaDigits = charArrayOf('೦', '೧', '೨', '೩', '೪', '೫', '೬', '೭', '೮', '೯')

    fun toKannadaDigits(number: Int): String {
        return number.toString().map { ch ->
            if (ch in '0'..'9') kannadaDigits[ch - '0'] else ch
        }.joinToString("")
    }

    fun getKannadaMonthYear(ym: YearMonth): String {
        val m = when (ym.monthValue) {
            1 -> "ಜನವರಿ"
            2 -> "ಫೆಬ್ರವರಿ"
            3 -> "ಮಾರ್ಚ್"
            4 -> "ಏಪ್ರಿಲ್"
            5 -> "ಮೇ"
            6 -> "ಜೂನ್"
            7 -> "ಜುಲೈ"
            8 -> "ಆಗಸ್ಟ್"
            9 -> "ಸೆಪ್ಟೆಂಬರ್"
            10 -> "ಅಕ್ಟೋಬರ್"
            11 -> "ನವೆಂಬರ್"
            12 -> "ಡಿಸೆಂಬರ್"
            else -> ""
        }
        return "$m ${toKannadaDigits(ym.year)}"
    }

    fun getKannadaMasaBanner(ym: YearMonth): String {
        val samvatsara = if (ym.year == 2026 || (ym.year == 2027 && ym.monthValue <= 3)) {
            "ಪರಾಭವ ಸಂವತ್ಸರ"
        } else {
            "ಪ್ಲವಂಗ ಸಂವತ್ಸರ"
        }
        val masa = when (ym.monthValue) {
            1 -> "ಪುಷ್ಯ / ಮಾಘ ಮಾಸ"
            2 -> "ಮಾಘ / ಫಾಲ್ಗುಣ ಮಾಸ"
            3 -> "ಫಾಲ್ಗುಣ / ಚೈತ್ರ ಮಾಸ"
            4 -> "ಚೈತ್ರ / ವೈಶಾಖ ಮಾಸ"
            5 -> "ವೈಶಾಖ / ಜ್ಯೇಷ್ಠ ಮಾಸ"
            6 -> "ಜ್ಯೇಷ್ಠ / ಆಷಾಢ ಮಾಸ"
            7 -> "ಆಷಾಢ / ಶ್ರಾವಣ ಮಾಸ"
            8 -> "ಶ್ರಾವಣ / ಭಾದ್ರಪದ ಮಾಸ"
            9 -> "ಭಾದ್ರಪದ / ಆಶ್ವಯುಜ ಮಾಸ"
            10 -> "ಆಶ್ವಯುಜ / ಕಾರ್ತಿಕ ಮಾಸ"
            11 -> "ಕಾರ್ತಿಕ / ಮಾರ್ಗಶಿರ ಮಾಸ"
            12 -> "ಮಾರ್ಗಶಿರ / ಪುಷ್ಯ ಮಾಸ"
            else -> ""
        }
        return "$samvatsara • $masa"
    }

    fun getKannadaWeekdayShort(day: DayOfWeek): String = when (day) {
        DayOfWeek.SUNDAY -> "ಭಾ"
        DayOfWeek.MONDAY -> "ಸೋ"
        DayOfWeek.TUESDAY -> "ಮಂ"
        DayOfWeek.WEDNESDAY -> "ಬು"
        DayOfWeek.THURSDAY -> "ಗು"
        DayOfWeek.FRIDAY -> "ಶು"
        DayOfWeek.SATURDAY -> "ಶ"
    }

    fun getKannadaWeekdayFull(day: DayOfWeek): String = when (day) {
        DayOfWeek.SUNDAY -> "ಭಾನುವಾರ"
        DayOfWeek.MONDAY -> "ಸೋಮವಾರ"
        DayOfWeek.TUESDAY -> "ಮಂಗಳವಾರ"
        DayOfWeek.WEDNESDAY -> "ಬುಧವಾರ"
        DayOfWeek.THURSDAY -> "ಗುರುವಾರ"
        DayOfWeek.FRIDAY -> "ಶುಕ್ರವಾರ"
        DayOfWeek.SATURDAY -> "ಶನಿವಾರ"
    }

    fun getKannadaMonthShort(monthValue: Int): String = when (monthValue) {
        1 -> "ಜನ"
        2 -> "ಫೆಬ್ರ"
        3 -> "ಮಾರ್ಚ್"
        4 -> "ಏಪ್ರಿ"
        5 -> "ಮೇ"
        6 -> "ಜೂನ್"
        7 -> "ಜುಲೈ"
        8 -> "ಆಗ"
        9 -> "ಸೆಪ್ಟೆಂ"
        10 -> "ಅಕ್ಟೋ"
        11 -> "ನವೆಂ"
        12 -> "ಡಿಸೆಂ"
        else -> ""
    }

    fun formatKannadaDate(date: LocalDate): String {
        return "${getKannadaWeekdayFull(date.dayOfWeek)}, ${getKannadaMonthShort(date.monthValue)} ${toKannadaDigits(date.dayOfMonth)}"
    }

    /**
     * Computes approximate Chandramana Paksha & Tithi label for quick Panchanga reference.
     */
    fun getPanchangaTithi(date: LocalDate): String {
        val refNewMoon = LocalDate.of(2026, 12, 9) // Margashira Amavasya reference
        val daysSince = ChronoUnit.DAYS.between(refNewMoon, date)
        val lunarDay = (((daysSince % 29.530588).let { if (it < 0) it + 29.530588 else it }).toInt() % 30) + 1
        val paksha = if (lunarDay <= 15) "ಶುಕ್ಲ ಪಕ್ಷ" else "ಕೃಷ್ಣ ಪಕ್ಷ"
        val tithiIndex = if (lunarDay <= 15) lunarDay else lunarDay - 15
        val tithiName = when (tithiIndex) {
            1 -> "ಪಾಡ್ಯ"
            2 -> "ಬಿದಿಗೆ"
            3 -> "ತದಿಗೆ"
            4 -> "ಚೌತಿ"
            5 -> "ಪಂಚಮಿ"
            6 -> "ಷಷ್ಠಿ"
            7 -> "ಸಪ್ತಮಿ"
            8 -> "ಅಷ್ಟಮಿ"
            9 -> "ನವಮಿ"
            10 -> "ದಶಮಿ"
            11 -> "ಏಕಾದಶಿ"
            12 -> "ದ್ವಾದಶಿ"
            13 -> "ತ್ರಯೋದಶಿ"
            14 -> "ಚತುರ್ದಶಿ"
            15 -> if (lunarDay == 15) "ಹುಣ್ಣಿಮೆ (ಪೌರ್ಣಮಿ)" else "ಅಮಾವಾಸ್ಯೆ"
            else -> "ಪಾಡ್ಯ"
        }
        return "$paksha • $tithiName"
    }

    fun localizeHoliday(holiday: HolidayInfo): KannadaHolidayText {
        return when {
            holiday.title.contains("New Year") -> KannadaHolidayText(
                "ಹೊಸ ವರ್ಷದ ದಿನ (New Year's Day)",
                "ಸಾರ್ವಜನಿಕ ರಜೆ",
                "ಗ್ರೆಗೋರಿಯನ್ ಕ್ಯಾಲೆಂಡರ್ ವರ್ಷದ ಮೊದಲ ದಿನವನ್ನು ಮತ್ತು ಹೊಸ ಆರಂಭವನ್ನು ಸೂಚಿಸುತ್ತದೆ.",
                "ಕುಟುಂಬದವರೊಂದಿಗೆ ಶುಭಾಶಯ ವಿನಿಮಯ ಮತ್ತು ಹೊಸ ಸಂಕಲ್ಪಗಳೊಂದಿಗೆ ಆಚರಿಸಲಾಗುತ್ತದೆ."
            )
            holiday.title.contains("Sankranti") -> KannadaHolidayText(
                "ಮಕರ ಸಂಕ್ರಾಂತಿ / ಸುಗ್ಗಿ ಹಬ್ಬ",
                "ಕರ್ನಾಟಕ ಸುಗ್ಗಿ ಹಬ್ಬ",
                "ಸೂರ್ಯನು ಮಕರ ರಾಶಿಗೆ ಪ್ರವೇಶಿಸುವ ಉತ್ತರಾಯಣ ಪುಣ್ಯಕಾಲ ಮತ್ತು ರೈತರ ಸುಗ್ಗಿಯ ಸಂಭ್ರಮದ ಹಬ್ಬ.",
                "ಎಳ್ಳು-ಬೆಲ್ಲ ಹಂಚುವುದು, ಕಬ್ಬು ಸವಿಯುವುದು ಮತ್ತು ಗಾಳಿಪಟ ಹಾರಿಸುವುದು ಈ ಹಬ್ಬದ ವಿಶೇಷ."
            )
            holiday.title.contains("Republic Day") -> KannadaHolidayText(
                "ಗಣರಾಜ್ಯೋತ್ಸವ (Republic Day)",
                "ರಾಷ್ಟ್ರೀಯ ಹಬ್ಬ",
                "೧೯೫೦ ಜನವರಿ ೨೬ ರಂದು ಭಾರತದ ಸಂವಿಧಾನ ಜಾರಿಗೆ ಬಂದ ಐತಿಹಾಸಿಕ ದಿನದ ಸ್ಮರಣೆ.",
                "ಧ್ವಜಾರೋಹಣ, ಸಂವಿಧಾನ ಗೌರವ ಮತ್ತು ಸಾಂಸ್ಕೃತಿಕ ಕಾರ್ಯಕ್ರಮಗಳೊಂದಿಗೆ ಆಚರಿಸಲಾಗುತ್ತದೆ."
            )
            holiday.title.contains("Ambedkar") -> KannadaHolidayText(
                "ಡಾ. ಬಿ. ಆರ್. ಅಂಬೇಡ್ಕರ್ ಜಯಂತಿ",
                "ರಾಷ್ಟ್ರೀಯ ಸ್ಮರಣಾರ್ಥ ದಿನ",
                "ಭಾರತ ಸಂವಿಧಾನದ ಶಿಲ್ಪಿ ಹಾಗೂ ಸಮಾಜ ಸುಧಾರಕ ಡಾ. ಬಾಬಾಸಾಹೇಬ್ ಅಂಬೇಡ್ಕರ್ ಅವರ ಜನ್ಮದಿನ.",
                "ಸಂವಿಧಾನದ ಮೌಲ್ಯಗಳು, ಸಮಾನತೆ ಮತ್ತು ಸಾಮಾಜಿಕ ನ್ಯಾಯದ ಕುರಿತು ವಿಚಾರ ಸಂಕಿರಣಗಳು."
            )
            holiday.title.contains("May Day") -> KannadaHolidayText(
                "ಕಾರ್ಮಿಕರ ದಿನಾಚರಣೆ (May Day)",
                "ಸಾರ್ವಜನಿಕ ರಜೆ",
                "ವಿಶ್ವದಾದ್ಯಂತ ಕಾರ್ಮಿಕರ ಶ್ರಮ, ಹಕ್ಕುಗಳು ಮತ್ತು ಕೊಡುಗೆಗಳನ್ನು ಗೌರವಿಸುವ ದಿನ.",
                "ಕಾರ್ಮಿಕ ಕಲ್ಯಾಣ ಕಾರ್ಯಕ್ರಮಗಳು ಮತ್ತು ಸೌಹಾರ್ದ ಕೂಟಗಳನ್ನು ಆಯೋಜಿಸಲಾಗುತ್ತದೆ."
            )
            holiday.title.contains("Independence Day") -> KannadaHolidayText(
                "ಸ್ವಾತಂತ್ರ್ಯ ದಿನಾಚರಣೆ",
                "ರಾಷ್ಟ್ರೀಯ ಹಬ್ಬ",
                "೧೯೪೭ ಆಗಸ್ಟ್ ೧೫ ರಂದು ಭಾರತವು ಬ್ರಿಟಿಷ್ ಆಳ್ವಿಕೆಯಿಂದ ಸ್ವಾತಂತ್ರ್ಯ ಪಡೆದ ಸುದಿನ.",
                "ತ್ರಿವರ್ಣ ಧ್ವಜಾರೋಹಣ, ದೇಶಭಕ್ತಿ ಗೀತೆಗಳು ಮತ್ತು ಸ್ವಾತಂತ್ರ್ಯ ಹೋರಾಟಗಾರರಿಗೆ ನಮನ."
            )
            holiday.title.contains("Gandhi Jayanti") -> KannadaHolidayText(
                "ಗಾಂಧಿ ಜಯಂತಿ",
                "ರಾಷ್ಟ್ರೀಯ ಹಬ್ಬ",
                "ರಾಷ್ಟ್ರಪಿತ ಮಹಾತ್ಮ ಗಾಂಧೀಜಿಯವರ ಜನ್ಮದಿನ ಹಾಗೂ ಅಂತರರಾಷ್ಟ್ರೀಯ ಅಹಿಂಸಾ ದಿನ.",
                "ಸರ್ವಧರ್ಮ ಪ್ರಾರ್ಥನೆ, ಸ್ವಚ್ಛತಾ ಅಭಿಯಾನ ಮತ್ತು ಅಹಿಂಸಾ ತತ್ವಗಳ ಸ್ಮರಣೆ."
            )
            holiday.title.contains("Rajyotsava") -> KannadaHolidayText(
                "ಕನ್ನಡ ರಾಜ್ಯೋತ್ಸವ",
                "ಕರ್ನಾಟಕ ರಾಜ್ಯೋತ್ಸವ ರಜೆ",
                "೧೯೫೬ ನವೆಂಬರ್ ೧ ರಂದು ಕನ್ನಡ ಮಾತನಾಡುವ ಪ್ರದೇಶಗಳೆಲ್ಲವೂ ಒಗ್ಗೂಡಿ ಕರ್ನಾಟಕ ರಾಜ್ಯ ಉದಯವಾದ ದಿನ.",
                "ಹಳದಿ-ಕೆಂಪು ಕನ್ನಡ ಧ್ವಜಾರೋಹಣ, ನಾಡಗೀತೆ ಗಾಯನ ಮತ್ತು ರಾಜ್ಯೋತ್ಸವ ಪ್ರಶಸ್ತಿ ಪ್ರದಾನ."
            )
            holiday.title.contains("Christmas") -> KannadaHolidayText(
                "ಕ್ರಿಸ್‌ಮಸ್ ಹಬ್ಬ (Christmas Day)",
                "ರಾಷ್ಟ್ರೀಯ ರಜೆ",
                "ಶಾಂತಿ, ಕರುಣೆ ಮತ್ತು ಪ್ರೀತಿಯ ಸಂದೇಶ ಸಾರಿದ ಯೇಸುಕ್ರಿಸ್ತರ ಜನ್ಮದಿನದ ಆಚರಣೆ.",
                "ಚರ್ಚ್‌ಗಳಲ್ಲಿ ವಿಶೇಷ ಪ್ರಾರ್ಥನೆ, ನಕ್ಷತ್ರ ದೀಪಾಲಂಕಾರ ಮತ್ತು ಕೇಕ್ ಹಂಚಿ ಸಂಭ್ರಮಿಸಲಾಗುತ್ತದೆ."
            )
            holiday.title.contains("Kisan Diwas") -> KannadaHolidayText(
                "ರೈತರ ದಿನಾಚರಣೆ (Kisan Diwas)",
                "ವಿಶೇಷ ದಿನಾಚರಣೆ",
                "ದೇಶದ ಅನ್ನದಾತರಾದ ರೈತರ ಶ್ರಮವನ್ನು ಗೌರವಿಸುವ ದಿನ ಹಾಗೂ ಮಾಜಿ ಪ್ರಧಾನಿ ಚೌಧರಿ ಚರಣ್ ಸಿಂಗ್ ಅವರ ಜನ್ಮದಿನ.",
                "ಕೃಷಿ ಮೇಳಗಳು, ರೈತ ಕಾರ್ಯಾಗಾರಗಳು ಮತ್ತು ಪ್ರಗತಿಪರ ರೈತರಿಗೆ ಸನ್ಮಾನ."
            )
            holiday.title.contains("Shivaratri") -> KannadaHolidayText(
                "ಮಹಾ ಶಿವರಾತ್ರಿ",
                "ಧಾರ್ಮಿಕ ಹಬ್ಬ",
                "ಅಜ್ಞಾನದ ಕತ್ತಲೆಯನ್ನು ಕಳೆದು ಆತ್ಮಜ್ಞಾನವನ್ನು ಬೆಳಗಿಸುವ ಶಿವನ ಆರಾಧನೆಯ ಪವಿತ್ರ ರಾತ್ರಿ.",
                "ಉಪವಾಸ, ಬಿಲ್ವಪತ್ರೆ ಅರ್ಪಣೆ, ಶಿವನಾಮ ಸ್ಮರಣೆ ಮತ್ತು ರಾತ್ರಿ ಜಾಗರಣೆ."
            )
            holiday.title.contains("Holi") -> KannadaHolidayText(
                "ಹೋಳಿ ಹಬ್ಬ (ಕಾಮನ ಹಬ್ಬ)",
                "ವಸಂತ ಋತುವಿನ ಹಬ್ಬ",
                "ವಸಂತ ಋತುವಿನ ಆಗಮನ ಮತ್ತು ಕೆಡುಕಿನ ಮೇಲೆ ಒಳಿತಿನ ವಿಜಯವನ್ನು ಸಾರುವ ಬಣ್ಣಗಳ ಹಬ್ಬ.",
                "ಕಾಮದಹನ, ನೈಸರ್ಗಿಕ ಬಣ್ಣಗಳ ಓಕುಳಿ ಮತ್ತು ಸಿಹಿ ಹಂಚುವ ಸಂಭ್ರಮ."
            )
            holiday.title.contains("Ugadi") -> KannadaHolidayText(
                "ಯುಗಾದಿ ಹಬ್ಬ (ಚಾಂದ್ರಮಾನ ಯುಗಾದಿ)",
                "ಕರ್ನಾಟಕ ರಾಜ್ಯ ರಜೆ",
                "ಕರ್ನಾಟಕ, ಆಂಧ್ರ ಮತ್ತು ತೆಲಂಗಾಣಗಳಲ್ಲಿ ಚಾಂದ್ರಮಾನ ಹೊಸ ವರ್ಷದ ಮೊದಲ ದಿನ.",
                "ಸುಖ-ದುಃಖಗಳನ್ನು ಸಮಾನವಾಗಿ ಸ್ವೀಕರಿಸುವ ಸಂಕೇತವಾಗಿ ಬೇವು-ಬೆಲ್ಲ ಸವಿಯುವುದು ಮತ್ತು ಪಂಚಾಂಗ ಶ್ರವಣ."
            )
            holiday.title.contains("Basava Jayanti") -> KannadaHolidayText(
                "ಬಸವ ಜಯಂತಿ",
                "ಕರ್ನಾಟಕ ರಾಜ್ಯ ರಜೆ",
                "೧೨ನೇ ಶತಮಾನದ ಕ್ರಾಂತಿಕಾರಿ ಸಮಾಜ ಸುಧಾರಕ, ಕಾಯಕ ಮತ್ತು ದಾಸೋಹ ತತ್ವಗಳ ಹರಿಕಾರ ವಿಶ್ವಗುರು ಬಸವಣ್ಣನವರ ಜಯಂತಿ.",
                "ವಚನ ಗಾಯನ, ಅನುಭವ ಮಂಟಪದ ತತ್ವ ಚಿಂತನೆ ಮತ್ತು ಸಾಮೂಹಿಕ ದಾಸೋಹ."
            )
            holiday.title.contains("Ganesh") -> KannadaHolidayText(
                "ವರಸಿದ್ಧಿ ವಿನಾಯಕ ವ್ರತ (ಗಣೇಶ ಚತುರ್ಥಿ)",
                "ಧಾರ್ಮಿಕ ಹಬ್ಬ",
                "ವಿಘ್ನ ನಿವಾರಕ ಹಾಗೂ ವಿದ್ಯೆ-ಬುದ್ಧಿಯ ಅಧಿದೇವತೆ ಶ್ರೀ ಗಣೇಶನ ಜನ್ಮದಿನ.",
                "ಮಣ್ಣಿನ ಗಣಪತಿ ಪ್ರತಿಷ್ಠಾಪನೆ, ಮೋದಕ-ಕಡುಬು ನೈವೇದ್ಯ ಮತ್ತು ಸಾಂಸ್ಕೃತಿಕ ಕಾರ್ಯಕ್ರಮಗಳು."
            )
            holiday.title.contains("Dasara") -> KannadaHolidayText(
                "ವಿಜಯದಶಮಿ (ಮೈಸೂರು ದಸರಾ)",
                "ನಾಡಹಬ್ಬ / ರಾಜ್ಯ ರಜೆ",
                "ದುಷ್ಟಶಕ್ತಿಗಳ ಸಂಹಾರ ಮತ್ತು ಧರ್ಮದ ವಿಜಯದ ಸಂಕೇತ; ಕರ್ನಾಟಕದ ಹೆಮ್ಮೆಯ ನಾಡಹಬ್ಬ.",
                "ಮೈಸೂರು ಜಂಬೂಸವಾರಿ, ಆಯುಧ ಪೂಜೆ ಮತ್ತು ಬನ್ನಿ ಎಲೆ ವಿನಿಮಯ."
            )
            holiday.title.contains("Deepavali") -> KannadaHolidayText(
                "ನರಕ ಚತುರ್ದಶಿ / ದೀಪಾವಳಿ",
                "ರಾಷ್ಟ್ರೀಯ ಬೆಳಕಿನ ಹಬ್ಬ",
                "ಕತ್ತಲೆಯಿಂದ ಬೆಳಕಿನೆಡೆಗೆ ಮತ್ತು ಅಜ್ಞಾನದಿಂದ ಜ್ಞಾನದೆಡೆಗೆ ಕೊಂಡೊಯ್ಯುವ ದೀಪಗಳ ಹಬ್ಬ.",
                "ಮಣ್ಣಿನ ಹಣತೆಗಳನ್ನು ಬೆಳಗುವುದು, ರಂಗೋಲಿ, ಅಭ್ಯಂಜನ ಸ್ನಾನ ಮತ್ತು ಸಿಹಿ ಹಂಚುವುದು."
            )
            else -> KannadaHolidayText(
                holiday.title,
                holiday.type,
                holiday.importance,
                holiday.tradition
            )
        }
    }
}


data class CalendarEvent(
    val id: Long,
    val date: LocalDate,
    val title: String,
    val startTime: String,
    val endTime: String = "",
    val location: String = "",
    val notes: String = "",
    val layer: CalendarLayer = CalendarLayer.MY_CALENDAR,
    val isCompleted: Boolean = false,
    val isFromGmail: Boolean = false
)

data class AppSettingsState(
    val activeAccount: String = "basub4615@gmail.com",
    val accounts: List<String> = listOf("basub4615@gmail.com"),
    val avatarPhotoPath: String? = null,
    val weekStartDay: DayOfWeek = DayOfWeek.SUNDAY,
    val showWeekNumbers: Boolean = false,
    val defaultDurationMinutes: Int = 60,
    val themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    val eventsFromGmail: Boolean = true,
    val timeFeedbackEnabled: Boolean = true,
    val showHolidayDescriptions: Boolean = true,
    val kannadaModeEnabled: Boolean = false,
    val showPanchangaCard: Boolean = true,
    val panchangaAutoExpand: Boolean = false,
    val showWeatherCard: Boolean = true,
    val weatherUseCustomLocation: Boolean = false,
    val weatherCustomNameEn: String = "",
    val weatherCustomNameKn: String = "",
    val weatherCustomLat: Double = 0.0,
    val weatherCustomLon: Double = 0.0,
    val weatherUseFahrenheit: Boolean = false,
    val showPrajavaniQuoteCard: Boolean = true,
    val prajavaniLiveFetchEnabled: Boolean = true,
    val showDailyRashiCard: Boolean = true,
    val selectedRashiIndex: Int = 0,
    val layerVisibility: Map<CalendarLayer, Boolean> = CalendarLayer.entries.associateWith { true },
    val layerColors: Map<CalendarLayer, Color> = CalendarLayer.entries.associateWith { it.defaultColor }
)

object AppStorage {
    private const val PREFS_NAME = "md3_calendar_pro_prefs"
    private const val KEY_EVENTS = "events_json"
    private const val KEY_SETTINGS = "settings_json"

    fun saveAvatarFromUri(context: Context, uri: Uri): String? {
        return runCatching {
            val input = context.contentResolver.openInputStream(uri) ?: return null
            val original = BitmapFactory.decodeStream(input)
            input.close()
            if (original == null) return null

            val scaled = Bitmap.createScaledBitmap(original, 256, 256, true)
            val file = File(context.filesDir, "google_avatar.png")
            FileOutputStream(file).use { out ->
                scaled.compress(Bitmap.CompressFormat.PNG, 95, out)
            }
            file.absolutePath
        }.getOrNull()
    }

    fun loadSettings(context: Context): AppSettingsState {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_SETTINGS, null) ?: return AppSettingsState()
        return try {
            val obj = JSONObject(raw)
            val accountsArr = obj.optJSONArray("accounts")
            val accounts = if (accountsArr != null && accountsArr.length() > 0) {
                (0 until accountsArr.length()).map { accountsArr.getString(it) }
            } else listOf("basub4615@gmail.com")

            val visObj = obj.optJSONObject("layerVisibility")
            val visibility = CalendarLayer.entries.associateWith { layer ->
                visObj?.optBoolean(layer.key, true) ?: true
            }

            val colObj = obj.optJSONObject("layerColors")
            val colors = CalendarLayer.entries.associateWith { layer ->
                if (colObj != null && colObj.has(layer.key)) {
                    Color(colObj.getInt(layer.key))
                } else layer.defaultColor
            }

            val savedAvatar = obj.optString("avatarPhotoPath", "").ifBlank { null }

            AppSettingsState(
                activeAccount = obj.optString("activeAccount", accounts.first()),
                accounts = accounts,
                avatarPhotoPath = savedAvatar,
                weekStartDay = DayOfWeek.entries.find { it.name == obj.optString("weekStartDay") }
                    ?: DayOfWeek.SUNDAY,
                showWeekNumbers = obj.optBoolean("showWeekNumbers", false),
                defaultDurationMinutes = obj.optInt("defaultDurationMinutes", 60),
                themeMode = AppThemeMode.entries.find { it.name == obj.optString("themeMode") }
                    ?: AppThemeMode.SYSTEM,
                eventsFromGmail = obj.optBoolean("eventsFromGmail", true),
                timeFeedbackEnabled = obj.optBoolean("timeFeedbackEnabled", true),
                showHolidayDescriptions = obj.optBoolean("showHolidayDescriptions", true),
                kannadaModeEnabled = obj.optBoolean("kannadaModeEnabled", false),
                showPanchangaCard = obj.optBoolean("showPanchangaCard", true),
                panchangaAutoExpand = obj.optBoolean("panchangaAutoExpand", false),
                showWeatherCard = obj.optBoolean("showWeatherCard", true),
                weatherUseCustomLocation = obj.optBoolean("weatherUseCustomLocation", false),
                weatherCustomNameEn = obj.optString("weatherCustomNameEn", ""),
                weatherCustomNameKn = obj.optString("weatherCustomNameKn", ""),
                weatherCustomLat = obj.optDouble("weatherCustomLat", 0.0),
                weatherCustomLon = obj.optDouble("weatherCustomLon", 0.0),
                weatherUseFahrenheit = obj.optBoolean("weatherUseFahrenheit", false),
                showPrajavaniQuoteCard = obj.optBoolean("showPrajavaniQuoteCard", true),
                prajavaniLiveFetchEnabled = obj.optBoolean("prajavaniLiveFetchEnabled", true),
                showDailyRashiCard = obj.optBoolean("showDailyRashiCard", true),
                selectedRashiIndex = obj.optInt("selectedRashiIndex", 0),
                layerVisibility = visibility,
                layerColors = colors
            )
        } catch (_: Exception) {
            AppSettingsState()
        }
    }

    fun saveSettings(context: Context, state: AppSettingsState) {
        val obj = JSONObject().apply {
            put("activeAccount", state.activeAccount)
            put("accounts", JSONArray(state.accounts))
            put("avatarPhotoPath", state.avatarPhotoPath ?: "")
            put("weekStartDay", state.weekStartDay.name)
            put("showWeekNumbers", state.showWeekNumbers)
            put("defaultDurationMinutes", state.defaultDurationMinutes)
            put("themeMode", state.themeMode.name)
            put("eventsFromGmail", state.eventsFromGmail)
            put("timeFeedbackEnabled", state.timeFeedbackEnabled)
            put("showHolidayDescriptions", state.showHolidayDescriptions)
            put("kannadaModeEnabled", state.kannadaModeEnabled)
            put("showPanchangaCard", state.showPanchangaCard)
            put("panchangaAutoExpand", state.panchangaAutoExpand)
            put("showWeatherCard", state.showWeatherCard)
            put("weatherUseCustomLocation", state.weatherUseCustomLocation)
            put("weatherCustomNameEn", state.weatherCustomNameEn)
            put("weatherCustomNameKn", state.weatherCustomNameKn)
            put("weatherCustomLat", state.weatherCustomLat)
            put("weatherCustomLon", state.weatherCustomLon)
            put("weatherUseFahrenheit", state.weatherUseFahrenheit)
            put("showPrajavaniQuoteCard", state.showPrajavaniQuoteCard)
            put("prajavaniLiveFetchEnabled", state.prajavaniLiveFetchEnabled)
            put("showDailyRashiCard", state.showDailyRashiCard)
            put("selectedRashiIndex", state.selectedRashiIndex)
            put("layerVisibility", JSONObject().apply {
                state.layerVisibility.forEach { (k, v) -> put(k.key, v) }
            })
            put("layerColors", JSONObject().apply {
                state.layerColors.forEach { (k, v) -> put(k.key, v.toArgb()) }
            })
        }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_SETTINGS, obj.toString())
            .apply()
    }

    fun loadEvents(context: Context): List<CalendarEvent> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_EVENTS, null) ?: return defaultEvents()
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { i ->
                val obj = arr.getJSONObject(i)
                CalendarEvent(
                    id = obj.getLong("id"),
                    date = LocalDate.parse(obj.getString("date")),
                    title = obj.getString("title"),
                    startTime = obj.optString("startTime", "09:00 AM"),
                    endTime = obj.optString("endTime", ""),
                    location = obj.optString("location", ""),
                    notes = obj.optString("notes", ""),
                    layer = CalendarLayer.entries.find { it.name == obj.optString("layer") }
                        ?: CalendarLayer.MY_CALENDAR,
                    isCompleted = obj.optBoolean("isCompleted", false),
                    isFromGmail = obj.optBoolean("isFromGmail", false)
                )
            }
        } catch (_: Exception) {
            defaultEvents()
        }
    }

    fun saveEvents(context: Context, events: List<CalendarEvent>) {
        val arr = JSONArray()
        events.forEach { e ->
            arr.put(JSONObject().apply {
                put("id", e.id)
                put("date", e.date.toString())
                put("title", e.title)
                put("startTime", e.startTime)
                put("endTime", e.endTime)
                put("location", e.location)
                put("notes", e.notes)
                put("layer", e.layer.name)
                put("isCompleted", e.isCompleted)
                put("isFromGmail", e.isFromGmail)
            })
        }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_EVENTS, arr.toString())
            .apply()
    }

    private fun defaultEvents(): List<CalendarEvent> = listOf(
        CalendarEvent(
            1L, LocalDate.now(), "Team Design Sync", "10:00 AM", "11:00 AM",
            "Google Meet", "Review MD3 tokens and dynamic color contrast", CalendarLayer.MY_CALENDAR
        ),
        CalendarEvent(
            2L, LocalDate.now(), "Submit Competitive Exam Checklist", "03:30 PM", "04:15 PM",
            "Study Desk", "Verify hall ticket & photo ID", CalendarLayer.TASKS
        ),
        CalendarEvent(
            3L, LocalDate.now().plusDays(2), "Family Dinner Gathering", "08:00 PM", "10:00 PM",
            "Home", "Weekend family get-together", CalendarLayer.FAMILY
        ),
        CalendarEvent(
            4L, LocalDate.of(LocalDate.now().year, 5, 8), "Basavaraj's Birthday", "12:00 AM", "11:59 PM",
            "", "Annual birthday reminder", CalendarLayer.BIRTHDAYS
        )
    )
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        HolidayTtsManager.warmUp(applicationContext)
        enableEdgeToEdge()
        setContent {
            val context = LocalContext.current
            var appSettings by remember { mutableStateOf(AppStorage.loadSettings(context)) }

            val systemDark = isSystemInDarkTheme()
            val darkTheme = when (appSettings.themeMode) {
                AppThemeMode.SYSTEM -> systemDark
                AppThemeMode.LIGHT -> false
                AppThemeMode.DARK -> true
            }

            val colorScheme = when {
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
                    if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
                }
                darkTheme -> darkColorScheme()
                else -> lightColorScheme()
            }

            MaterialTheme(colorScheme = colorScheme) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    Md3CalendarRoot(
                        settings = appSettings,
                        onUpdateSettings = { updated ->
                            appSettings = updated
                            AppStorage.saveSettings(context, updated)
                        }
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Md3CalendarRoot(
    settings: AppSettingsState,
    onUpdateSettings: (AppSettingsState) -> Unit
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)

    val today = remember { LocalDate.now() }
    var currentMonth by remember { mutableStateOf(YearMonth.from(today)) }
    var selectedDate by remember { mutableStateOf(today) }
    var viewMode by remember { mutableStateOf(CalendarViewMode.MONTH) }
    var searchActive by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }

    var showSettingsScreen by remember { mutableStateOf(false) }
    var showAccountSwitcherDialog by remember { mutableStateOf(false) }
    var showHelpDialog by remember { mutableStateOf(false) }
    var editingEvent by remember { mutableStateOf<CalendarEvent?>(null) }
    var showEditorSheet by remember { mutableStateOf(false) }
    var showJumpDateDialog by remember { mutableStateOf(false) }
    var refreshSpinCount by remember { mutableIntStateOf(0) }

    val events = remember {
        mutableStateListOf<CalendarEvent>().apply {
            addAll(AppStorage.loadEvents(context))
        }
    }

    fun persistEvents() {
        AppStorage.saveEvents(context, events)
    }

    fun closeSearch() {
        focusManager.clearFocus()
        searchQuery = ""
        searchActive = false
    }

    BackHandler(enabled = showSettingsScreen || drawerState.isOpen || searchActive) {
        when {
            showSettingsScreen -> showSettingsScreen = false
            drawerState.isOpen -> scope.launch { drawerState.close() }
            searchActive -> closeSearch()
        }
    }

    fun deleteEventWithUndo(event: CalendarEvent) {
        events.removeAll { it.id == event.id }
        persistEvents()
        scope.launch {
            val res = snackbarHostState.showSnackbar(
                message = "Deleted \"${event.title}\"",
                actionLabel = "Undo",
                duration = SnackbarDuration.Short
            )
            if (res == SnackbarResult.ActionPerformed) {
                events.add(event)
                persistEvents()
            }
        }
    }

    AnimatedContent(
        targetState = showSettingsScreen,
        transitionSpec = {
            if (targetState) {
                (fadeIn(tween(240)) + slideInHorizontally(tween(260)) { it / 5 }) togetherWith
                    (fadeOut(tween(180)) + slideOutHorizontally(tween(200)) { -it / 6 })
            } else {
                (fadeIn(tween(240)) + slideInHorizontally(tween(260)) { -it / 6 }) togetherWith
                    (fadeOut(tween(180)) + slideOutHorizontally(tween(200)) { it / 5 })
            }
        },
        label = "ScreenNavigation"
    ) { inSettings ->
        if (inSettings) {
            CalendarSettingsScreen(
                settings = settings,
                onUpdateSettings = onUpdateSettings,
                onOpenAccountsManager = { showAccountSwitcherDialog = true },
                onImportGmailEvents = {
                    val existingTitles = events.map { it.title }.toSet()
                    val imported = listOf(
                        CalendarEvent(
                            id = System.currentTimeMillis() + 1,
                            date = today.plusDays(1),
                            title = "Gmail: Package Delivery Window",
                            startTime = "02:00 PM",
                            endTime = "04:00 PM",
                            location = "Anekal, Karnataka",
                            notes = "Auto-extracted from order confirmation email",
                            layer = CalendarLayer.MY_CALENDAR,
                            isFromGmail = true
                        ),
                        CalendarEvent(
                            id = System.currentTimeMillis() + 2,
                            date = LocalDate.of(2026, 12, 23),
                            title = "Gmail: Exam Admit Card & Reporting",
                            startTime = "08:30 AM",
                            endTime = "11:30 AM",
                            location = "Exam Center",
                            notes = "Auto-extracted from recruitment notification",
                            layer = CalendarLayer.TASKS,
                            isFromGmail = true
                        )
                    ).filter { it.title !in existingTitles }

                    if (imported.isNotEmpty()) {
                        events.addAll(imported)
                        persistEvents()
                    }
                    imported.size
                },
                onBack = { showSettingsScreen = false }
            )
        } else {
            ModalNavigationDrawer(
                drawerState = drawerState,
                drawerContent = {
                    ModalDrawerSheet(
                        drawerShape = RoundedCornerShape(topEnd = 28.dp, bottomEnd = 28.dp),
                        drawerContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.width(305.dp)
                    ) {
                        CalendarNavigationDrawerContent(
                            viewMode = viewMode,
                            settings = settings,
                            refreshSpinCount = refreshSpinCount,
                            onSelectViewMode = { mode ->
                                viewMode = mode
                                scope.launch { drawerState.close() }
                            },
                            onRefresh = {
                                refreshSpinCount++
                                scope.launch {
                                    drawerState.close()
                                    snackbarHostState.showSnackbar("Synced calendar for ${settings.activeAccount}")
                                }
                            },
                            onAccountClick = {
                                scope.launch { drawerState.close() }
                                showAccountSwitcherDialog = true
                            },
                            onToggleLayer = { layer ->
                                val current = settings.layerVisibility[layer] ?: true
                                val updatedMap = settings.layerVisibility.toMutableMap().apply {
                                    put(layer, !current)
                                }
                                onUpdateSettings(settings.copy(layerVisibility = updatedMap))
                            },
                            onOpenSettings = {
                                scope.launch { drawerState.close() }
                                showSettingsScreen = true
                            },
                            onOpenHelp = {
                                scope.launch { drawerState.close() }
                                showHelpDialog = true
                            }
                        )
                    }
                }
            ) {
                Scaffold(
                    snackbarHost = { SnackbarHost(snackbarHostState) },
                    topBar = {
                        Surface(
                            color = MaterialTheme.colorScheme.surface,
                            modifier = Modifier.statusBarsPadding()
                        ) {
                            val emphasizedEasing = remember { CubicBezierEasing(0.2f, 0.0f, 0.0f, 1.0f) }

                            AnimatedContent(
                                targetState = searchActive,
                                transitionSpec = {
                                    if (targetState) {
                                        // Expanding into Search Bar from top-right search button origin
                                        (fadeIn(animationSpec = tween(220, delayMillis = 70, easing = emphasizedEasing)) +
                                            scaleIn(
                                                animationSpec = tween(280, delayMillis = 40, easing = emphasizedEasing),
                                                initialScale = 0.86f,
                                                transformOrigin = TransformOrigin(0.88f, 0.35f)
                                            )) togetherWith
                                            fadeOut(animationSpec = tween(110, easing = LinearEasing)) using
                                            SizeTransform(
                                                clip = false,
                                                sizeAnimationSpec = { _, _ ->
                                                    tween(durationMillis = 260, easing = emphasizedEasing)
                                                }
                                            )
                                    } else {
                                        // Collapsing Search Bar back into Header smoothly
                                        fadeIn(animationSpec = tween(220, delayMillis = 80, easing = emphasizedEasing)) togetherWith
                                            (fadeOut(animationSpec = tween(140, easing = LinearEasing)) +
                                                scaleOut(
                                                    animationSpec = tween(200, easing = emphasizedEasing),
                                                    targetScale = 0.88f,
                                                    transformOrigin = TransformOrigin(0.88f, 0.35f)
                                                )) using
                                            SizeTransform(
                                                clip = false,
                                                sizeAnimationSpec = { _, _ ->
                                                    tween(durationMillis = 250, easing = emphasizedEasing)
                                                }
                                            )
                                    }
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                                label = "TopBarSearchMorph"
                            ) { isSearching ->
                                if (isSearching) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 4.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Md3DockedSearchBar(
                                            query = searchQuery,
                                            onQueryChange = { searchQuery = it },
                                            onBack = { closeSearch() },
                                            onClear = { searchQuery = "" }
                                        )
                                    }
                                } else {
                                    Column(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        // Row 1: Menu + Full Unclipped Month Title + Search + Google Account Avatar
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            IconButton(
                                                onClick = { scope.launch { drawerState.open() } },
                                                modifier = Modifier.size(40.dp)
                                            ) {
                                                Icon(Icons.Default.Menu, contentDescription = "Open menu")
                                            }

                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .clip(RoundedCornerShape(8.dp))
                                                    .clickable { showJumpDateDialog = true }
                                                    .padding(horizontal = 4.dp, vertical = 2.dp)
                                            ) {
                                                Text(
                                                    text = if (settings.kannadaModeEnabled) {
                                                        KannadaCalendarHelper.getKannadaMonthYear(currentMonth)
                                                    } else {
                                                        currentMonth.format(DateTimeFormatter.ofPattern("MMMM yyyy"))
                                                    },
                                                    style = MaterialTheme.typography.titleLarge,
                                                    fontWeight = FontWeight.Bold,
                                                    maxLines = 1,
                                                    softWrap = false,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Icon(
                                                    imageVector = Icons.Default.ArrowDropDown,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(22.dp)
                                                )
                                            }

                                            IconButton(
                                                onClick = { searchActive = true },
                                                modifier = Modifier.size(38.dp)
                                            ) {
                                                Icon(
                                                    Icons.Default.Search,
                                                    contentDescription = "Search",
                                                    modifier = Modifier.size(21.dp)
                                                )
                                            }

                                            Box(
                                                modifier = Modifier
                                                    .clip(CircleShape)
                                                    .clickable { showAccountSwitcherDialog = true }
                                            ) {
                                                GoogleAccountAvatar(
                                                    accountEmail = settings.activeAccount,
                                                    customPhotoPath = settings.avatarPhotoPath,
                                                    size = 34.dp,
                                                    showCornerBadge = false
                                                )
                                            }
                                        }

                                        // Row 2: Masa / Status Subtitle on Left + Today, Kannada & Date-Jump Pills on Right
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(start = 10.dp, end = 2.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            val totalToday = events.count {
                                                it.date == today &&
                                                    !it.isCompleted &&
                                                    (settings.layerVisibility[it.layer] ?: true)
                                            }
                                            Text(
                                                text = if (settings.kannadaModeEnabled) {
                                                    KannadaCalendarHelper.getKannadaMasaBanner(currentMonth)
                                                } else if (totalToday == 0) {
                                                    "All caught up today"
                                                } else {
                                                    "$totalToday pending today"
                                                },
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                softWrap = false,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f)
                                            )

                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                AnimatedVisibility(
                                                    visible = selectedDate != today || currentMonth != YearMonth.from(today),
                                                    enter = fadeIn(tween(180)) + scaleIn(tween(180), initialScale = 0.88f),
                                                    exit = fadeOut(tween(140)) + scaleOut(tween(140), targetScale = 0.88f)
                                                ) {
                                                    Surface(
                                                        onClick = {
                                                            selectedDate = today
                                                            currentMonth = YearMonth.from(today)
                                                        },
                                                        shape = CircleShape,
                                                        color = MaterialTheme.colorScheme.primaryContainer,
                                                        modifier = Modifier.height(28.dp)
                                                    ) {
                                                        Box(
                                                            contentAlignment = Alignment.Center,
                                                            modifier = Modifier.padding(horizontal = 10.dp)
                                                        ) {
                                                            Text(
                                                                text = if (settings.kannadaModeEnabled) "ಇಂದು" else "Today",
                                                                style = MaterialTheme.typography.labelSmall,
                                                                fontWeight = FontWeight.Bold,
                                                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                                                maxLines = 1,
                                                                softWrap = false
                                                            )
                                                        }
                                                    }
                                                }

                                                Surface(
                                                    onClick = {
                                                        onUpdateSettings(
                                                            settings.copy(kannadaModeEnabled = !settings.kannadaModeEnabled)
                                                        )
                                                    },
                                                    shape = CircleShape,
                                                    color = if (settings.kannadaModeEnabled) MaterialTheme.colorScheme.secondaryContainer
                                                    else MaterialTheme.colorScheme.surfaceContainerHigh,
                                                    modifier = Modifier.height(28.dp)
                                                ) {
                                                    Box(
                                                        contentAlignment = Alignment.Center,
                                                        modifier = Modifier.padding(horizontal = 10.dp)
                                                    ) {
                                                        Text(
                                                            text = if (settings.kannadaModeEnabled) "ಕನ್ನಡ" else "EN / ಕ",
                                                            fontWeight = FontWeight.Bold,
                                                            style = MaterialTheme.typography.labelSmall,
                                                            color = if (settings.kannadaModeEnabled) MaterialTheme.colorScheme.onSecondaryContainer
                                                            else MaterialTheme.colorScheme.onSurfaceVariant,
                                                            maxLines = 1,
                                                            softWrap = false
                                                        )
                                                    }
                                                }

                                                Surface(
                                                    onClick = { showJumpDateDialog = true },
                                                    shape = CircleShape,
                                                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                                    modifier = Modifier.size(28.dp)
                                                ) {
                                                    Box(contentAlignment = Alignment.Center) {
                                                        Icon(
                                                            imageVector = Icons.Default.CalendarMonth,
                                                            contentDescription = "Select date",
                                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                            modifier = Modifier.size(16.dp)
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    },
                    floatingActionButton = {
                        ExtendedFloatingActionButton(
                            onClick = {
                                editingEvent = null
                                showEditorSheet = true
                            },
                            icon = { Icon(Icons.Default.Add, contentDescription = null) },
                            text = { Text("New Event") },
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                ) { innerPadding ->
                    val holidaysEnabled = settings.layerVisibility[CalendarLayer.HOLIDAYS] ?: true
                    val visibleEvents = remember(events.size, events.toList(), settings.layerVisibility) {
                        events.filter { settings.layerVisibility[it.layer] ?: true }
                    }

                    Column(
                        modifier = Modifier
                            .padding(innerPadding)
                            .fillMaxSize()
                            .padding(horizontal = 16.dp)
                    ) {
                        val effectiveView = if (searchActive) CalendarViewMode.SCHEDULE else viewMode

                        AnimatedVisibility(
                            visible = effectiveView in listOf(
                                CalendarViewMode.MONTH,
                                CalendarViewMode.WEEK,
                                CalendarViewMode.THREE_DAYS
                            ),
                            enter = fadeIn(tween(220)) + expandVertically(
                                spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium)
                            ),
                            exit = fadeOut(tween(160)) + shrinkVertically(
                                spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium)
                            )
                        ) {
                            Surface(
                                shape = RoundedCornerShape(20.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 10.dp)
                            ) {
                                Column(modifier = Modifier.padding(12.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        IconButton(onClick = {
                                            when (effectiveView) {
                                                CalendarViewMode.MONTH -> currentMonth = currentMonth.minusMonths(1)
                                                CalendarViewMode.WEEK -> {
                                                    selectedDate = selectedDate.minusWeeks(1)
                                                    currentMonth = YearMonth.from(selectedDate)
                                                }
                                                CalendarViewMode.THREE_DAYS -> {
                                                    selectedDate = selectedDate.minusDays(3)
                                                    currentMonth = YearMonth.from(selectedDate)
                                                }
                                                else -> {}
                                            }
                                        }) {
                                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Previous")
                                        }

                                        Text(
                                            text = when (effectiveView) {
                                                CalendarViewMode.MONTH -> if (settings.kannadaModeEnabled) {
                                                    KannadaCalendarHelper.getKannadaMonthYear(currentMonth)
                                                } else {
                                                    currentMonth.format(DateTimeFormatter.ofPattern("MMMM yyyy"))
                                                }
                                                CalendarViewMode.WEEK -> {
                                                    val ws = getWeekStart(selectedDate, settings.weekStartDay)
                                                    val we = ws.plusDays(6)
                                                    if (settings.kannadaModeEnabled) {
                                                        "${KannadaCalendarHelper.getKannadaMonthShort(ws.monthValue)} ${KannadaCalendarHelper.toKannadaDigits(ws.dayOfMonth)} – ${KannadaCalendarHelper.getKannadaMonthShort(we.monthValue)} ${KannadaCalendarHelper.toKannadaDigits(we.dayOfMonth)}"
                                                    } else {
                                                        "${ws.format(DateTimeFormatter.ofPattern("MMM d"))} – ${we.format(DateTimeFormatter.ofPattern("MMM d"))}"
                                                    }
                                                }
                                                CalendarViewMode.THREE_DAYS -> {
                                                    val end3 = selectedDate.plusDays(2)
                                                    if (settings.kannadaModeEnabled) {
                                                        "${KannadaCalendarHelper.getKannadaMonthShort(selectedDate.monthValue)} ${KannadaCalendarHelper.toKannadaDigits(selectedDate.dayOfMonth)} – ${KannadaCalendarHelper.getKannadaMonthShort(end3.monthValue)} ${KannadaCalendarHelper.toKannadaDigits(end3.dayOfMonth)}"
                                                    } else {
                                                        "${selectedDate.format(DateTimeFormatter.ofPattern("MMM d"))} – ${end3.format(DateTimeFormatter.ofPattern("MMM d"))}"
                                                    }
                                                }
                                                else -> ""
                                            },
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(8.dp))
                                                .clickable { showJumpDateDialog = true }
                                                .padding(horizontal = 8.dp, vertical = 4.dp)
                                        )

                                        IconButton(onClick = {
                                            when (effectiveView) {
                                                CalendarViewMode.MONTH -> currentMonth = currentMonth.plusMonths(1)
                                                CalendarViewMode.WEEK -> {
                                                    selectedDate = selectedDate.plusWeeks(1)
                                                    currentMonth = YearMonth.from(selectedDate)
                                                }
                                                CalendarViewMode.THREE_DAYS -> {
                                                    selectedDate = selectedDate.plusDays(3)
                                                    currentMonth = YearMonth.from(selectedDate)
                                                }
                                                else -> {}
                                            }
                                        }) {
                                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Next")
                                        }
                                    }

                                    when (effectiveView) {
                                        CalendarViewMode.MONTH -> {
                                            val orderedDays = remember(settings.weekStartDay) {
                                                (0 until 7).map { settings.weekStartDay.plus(it.toLong()) }
                                            }
                                            Row(modifier = Modifier.fillMaxWidth()) {
                                                if (settings.showWeekNumbers) {
                                                    Text(
                                                        text = "W",
                                                        modifier = Modifier.width(26.dp),
                                                        textAlign = TextAlign.Center,
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.primary
                                                    )
                                                }
                                                val isDark = isSystemInDarkTheme()
                                                val sundayHeaderRed = if (isDark) Color(0xFFFF4D4D) else Color(0xFFD50000)
                                                orderedDays.forEach { day ->
                                                    val isSun = day == DayOfWeek.SUNDAY
                                                    Box(
                                                        contentAlignment = Alignment.Center,
                                                        modifier = Modifier.weight(1f)
                                                    ) {
                                                        Box(
                                                            contentAlignment = Alignment.Center,
                                                            modifier = if (isSun) {
                                                                Modifier
                                                                    .size(width = 34.dp, height = 26.dp)
                                                                    .clip(RoundedCornerShape(10.dp))
                                                                    .background(sundayHeaderRed.copy(alpha = if (isDark) 0.16f else 0.10f))
                                                                    .border(1.dp, sundayHeaderRed.copy(alpha = if (isDark) 0.45f else 0.35f), RoundedCornerShape(10.dp))
                                                            } else {
                                                                Modifier.height(26.dp)
                                                            }
                                                        ) {
                                                            Text(
                                                                text = if (settings.kannadaModeEnabled) {
                                                                    KannadaCalendarHelper.getKannadaWeekdayShort(day)
                                                                } else {
                                                                    day.getDisplayName(TextStyle.NARROW, Locale.getDefault())
                                                                },
                                                                textAlign = TextAlign.Center,
                                                                style = MaterialTheme.typography.labelMedium,
                                                                fontWeight = if (isSun) FontWeight.Bold else FontWeight.SemiBold,
                                                                color = if (isSun) sundayHeaderRed else MaterialTheme.colorScheme.onSurfaceVariant
                                                            )
                                                        }
                                                    }
                                                }
                                            }

                                            Spacer(modifier = Modifier.height(6.dp))

                                            Crossfade(
                                                targetState = currentMonth,
                                                animationSpec = tween(200),
                                                label = "MonthGridCrossfade"
                                            ) { monthToDraw ->
                                                val firstDayOfMonth = monthToDraw.atDay(1)
                                                val startOffset = (firstDayOfMonth.dayOfWeek.value - settings.weekStartDay.value + 7) % 7
                                                val daysInMonth = monthToDraw.lengthOfMonth()
                                                val rowCount = (startOffset + daysInMonth + 6) / 7
                                                val weekFields = WeekFields.of(settings.weekStartDay, 1)

                                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                                    for (row in 0 until rowCount) {
                                                        val rowFirstValidDay = (row * 7 - startOffset + 1).coerceIn(1, daysInMonth)
                                                        val weekNum = monthToDraw.atDay(rowFirstValidDay).get(weekFields.weekOfWeekBasedYear())

                                                        Row(
                                                            modifier = Modifier.fillMaxWidth(),
                                                            verticalAlignment = Alignment.CenterVertically
                                                        ) {
                                                            if (settings.showWeekNumbers) {
                                                                Text(
                                                                    text = weekNum.toString(),
                                                                    modifier = Modifier.width(26.dp),
                                                                    textAlign = TextAlign.Center,
                                                                    style = MaterialTheme.typography.labelSmall,
                                                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f)
                                                                )
                                                            }
                                                            for (col in 0 until 7) {
                                                                val cellIndex = row * 7 + col
                                                                val dayNumber = cellIndex - startOffset + 1
                                                                if (dayNumber in 1..daysInMonth) {
                                                                    val date = monthToDraw.atDay(dayNumber)
                                                                    DayCell(
                                                                        date = date,
                                                                        isSelected = date == selectedDate,
                                                                        isToday = date == today,
                                                                        holiday = if (holidaysEnabled) HolidayRepository.getHoliday(date) else null,
                                                                        dayEvents = visibleEvents.filter { it.date == date },
                                                                        layerColors = settings.layerColors,
                                                                        kannadaMode = settings.kannadaModeEnabled,
                                                                        onClick = { selectedDate = date },
                                                                        modifier = Modifier.weight(1f)
                                                                    )
                                                                } else {
                                                                    Spacer(modifier = Modifier.weight(1f).height(46.dp))
                                                                }
                                                            }
                                                        }
                                                    }
                                                }
                                            }
                                        }

                                        CalendarViewMode.WEEK -> {
                                            val weekStart = getWeekStart(selectedDate, settings.weekStartDay)
                                            Row(modifier = Modifier.fillMaxWidth()) {
                                                for (i in 0 until 7) {
                                                    val date = weekStart.plusDays(i.toLong())
                                                    Column(
                                                        modifier = Modifier.weight(1f),
                                                        horizontalAlignment = Alignment.CenterHorizontally
                                                    ) {
                                                        val isDarkWeek = isSystemInDarkTheme()
                                                        val sunWeekRed = if (isDarkWeek) Color(0xFFFF4D4D) else Color(0xFFD50000)
                                                        val isSunWeek = date.dayOfWeek == DayOfWeek.SUNDAY
                                                        Box(
                                                            contentAlignment = Alignment.Center,
                                                            modifier = if (isSunWeek) {
                                                                Modifier
                                                                    .padding(bottom = 2.dp)
                                                                    .size(width = 32.dp, height = 22.dp)
                                                                    .clip(RoundedCornerShape(8.dp))
                                                                    .background(sunWeekRed.copy(alpha = if (isDarkWeek) 0.16f else 0.10f))
                                                                    .border(1.dp, sunWeekRed.copy(alpha = if (isDarkWeek) 0.45f else 0.35f), RoundedCornerShape(8.dp))
                                                            } else {
                                                                Modifier.padding(bottom = 2.dp).height(22.dp)
                                                            }
                                                        ) {
                                                            Text(
                                                                text = if (settings.kannadaModeEnabled) {
                                                                    KannadaCalendarHelper.getKannadaWeekdayShort(date.dayOfWeek)
                                                                } else {
                                                                    date.dayOfWeek.getDisplayName(TextStyle.NARROW, Locale.getDefault())
                                                                },
                                                                style = MaterialTheme.typography.labelSmall,
                                                                fontWeight = if (isSunWeek) FontWeight.Bold else FontWeight.Medium,
                                                                color = if (isSunWeek) sunWeekRed else MaterialTheme.colorScheme.onSurfaceVariant
                                                            )
                                                        }
                                                        DayCell(
                                                            date = date,
                                                            isSelected = date == selectedDate,
                                                            isToday = date == today,
                                                            holiday = if (holidaysEnabled) HolidayRepository.getHoliday(date) else null,
                                                            dayEvents = visibleEvents.filter { it.date == date },
                                                            layerColors = settings.layerColors,
                                                            kannadaMode = settings.kannadaModeEnabled,
                                                            onClick = {
                                                                selectedDate = date
                                                                currentMonth = YearMonth.from(date)
                                                            },
                                                            modifier = Modifier.fillMaxWidth()
                                                        )
                                                    }
                                                }
                                            }
                                        }

                                        CalendarViewMode.THREE_DAYS -> {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                for (i in 0 until 3) {
                                                    val date = selectedDate.plusDays(i.toLong())
                                                    val isSel = i == 0
                                                    Surface(
                                                        onClick = {
                                                            selectedDate = date
                                                            currentMonth = YearMonth.from(date)
                                                        },
                                                        shape = RoundedCornerShape(14.dp),
                                                        color = if (isSel) MaterialTheme.colorScheme.primaryContainer
                                                        else MaterialTheme.colorScheme.surfaceContainer,
                                                        modifier = Modifier.weight(1f)
                                                    ) {
                                                        Column(
                                                            modifier = Modifier.padding(vertical = 10.dp, horizontal = 8.dp),
                                                            horizontalAlignment = Alignment.CenterHorizontally
                                                        ) {
                                                            Text(
                                                                text = date.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault()),
                                                                style = MaterialTheme.typography.labelSmall,
                                                                color = if (isSel) MaterialTheme.colorScheme.onPrimaryContainer
                                                                else MaterialTheme.colorScheme.onSurfaceVariant
                                                            )
                                                            Text(
                                                                text = date.dayOfMonth.toString(),
                                                                style = MaterialTheme.typography.titleMedium,
                                                                fontWeight = FontWeight.Bold,
                                                                color = if (isSel) MaterialTheme.colorScheme.onPrimaryContainer
                                                                else MaterialTheme.colorScheme.onSurface
                                                            )
                                                            val count = visibleEvents.count { it.date == date }
                                                            Text(
                                                                text = if (count == 0) "Free" else "$count events",
                                                                style = MaterialTheme.typography.labelSmall,
                                                                color = MaterialTheme.colorScheme.primary
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                        }

                                        else -> {}
                                    }
                                }
                            }
                        }

                        val selectedHoliday = remember(selectedDate, holidaysEnabled) {
                            if (holidaysEnabled) HolidayRepository.getHoliday(selectedDate) else null
                        }
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .verticalScroll(rememberScrollState())
                        ) {

                        // Today / Selected Day & Date Header (directly on top of Daily Panchanga)
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 10.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = if (selectedDate == LocalDate.now()) {
                                            if (settings.kannadaModeEnabled) {
                                                "ಇಂದು, ${selectedDate.format(DateTimeFormatter.ofPattern("MMM d"))}"
                                            } else {
                                                "Today, ${selectedDate.format(DateTimeFormatter.ofPattern("MMM d"))}"
                                            }
                                        } else {
                                            selectedDate.format(DateTimeFormatter.ofPattern("EEEE, MMM d"))
                                        },
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = selectedDate.format(DateTimeFormatter.ofPattern("EEEE • MMMM d, yyyy")),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Surface(
                                    shape = CircleShape,
                                    color = if (selectedDate == LocalDate.now()) {
                                        MaterialTheme.colorScheme.primaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.secondaryContainer
                                    }
                                ) {
                                    Text(
                                        text = if (selectedDate == LocalDate.now()) {
                                            if (settings.kannadaModeEnabled) "ಇಂದು" else "TODAY"
                                        } else {
                                            if (settings.kannadaModeEnabled) "ಆಯ್ಕೆ" else "SELECTED"
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = if (selectedDate == LocalDate.now()) {
                                            MaterialTheme.colorScheme.onPrimaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.onSecondaryContainer
                                        },
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }
                        AnimatedVisibility(
                            visible = selectedHoliday != null && !searchActive && effectiveView != CalendarViewMode.SCHEDULE,
                            enter = fadeIn(tween(240)) + expandVertically(tween(240)),
                            exit = fadeOut(tween(180)) + shrinkVertically(tween(180))
                        ) {
                            selectedHoliday?.let { holiday ->
                                HolidaySymbolCard(
                                    holiday = holiday,
                                    showDescription = settings.showHolidayDescriptions,
                                    kannadaMode = settings.kannadaModeEnabled,
                                    onToggleDescription = {
                                        onUpdateSettings(
                                            settings.copy(showHolidayDescriptions = !settings.showHolidayDescriptions)
                                        )
                                    },
                                    modifier = Modifier.padding(bottom = 10.dp)
                                )
                            }
                        }

                        AnimatedVisibility(
                            visible = settings.showPanchangaCard && !searchActive && effectiveView != CalendarViewMode.SCHEDULE,
                            enter = fadeIn(tween(220)) + expandVertically(tween(220)),
                            exit = fadeOut(tween(160)) + shrinkVertically(tween(160))
                        ) {
                            DailyPanchangaCard(
                                date = selectedDate,
                                kannadaMode = settings.kannadaModeEnabled,
                                autoExpand = settings.panchangaAutoExpand,
                                modifier = Modifier.padding(bottom = 10.dp)
                            )
                        }

                        AnimatedVisibility(
                            visible = settings.showWeatherCard && !searchActive && effectiveView != CalendarViewMode.SCHEDULE,
                            enter = fadeIn(tween(220)) + expandVertically(tween(220)),
                            exit = fadeOut(tween(160)) + shrinkVertically(tween(160))
                        ) {
                            LiveOemWeatherCard(
                                kannadaMode = settings.kannadaModeEnabled,
                                useCustomLocation = settings.weatherUseCustomLocation,
                                customNameEn = settings.weatherCustomNameEn,
                                customNameKn = settings.weatherCustomNameKn,
                                customLat = settings.weatherCustomLat,
                                customLon = settings.weatherCustomLon,
                                useFahrenheit = settings.weatherUseFahrenheit,
                                onSelectCustomLocation = { loc ->
                                    val label = loc.displayLabel()
                                    onUpdateSettings(
                                        settings.copy(
                                            weatherUseCustomLocation = true,
                                            weatherCustomNameEn = label,
                                            weatherCustomNameKn = label,
                                            weatherCustomLat = loc.latitude,
                                            weatherCustomLon = loc.longitude
                                        )
                                    )
                                },
                                onResetToCurrentLocation = {
                                    onUpdateSettings(
                                        settings.copy(
                                            weatherUseCustomLocation = false,
                                            weatherCustomNameEn = "",
                                            weatherCustomNameKn = "",
                                            weatherCustomLat = 0.0,
                                            weatherCustomLon = 0.0
                                        )
                                    )
                                },
                                modifier = Modifier.padding(bottom = 10.dp)
                            )
                        }

                        AnimatedVisibility(
                            visible = settings.showPrajavaniQuoteCard && !searchActive && effectiveView != CalendarViewMode.SCHEDULE,
                            enter = fadeIn(tween(220)) + expandVertically(tween(220)),
                            exit = fadeOut(tween(160)) + shrinkVertically(tween(160))
                        ) {
                            PrajavaniDailyQuoteCard(
                                date = selectedDate,
                                kannadaMode = settings.kannadaModeEnabled,
                                liveFetchEnabled = settings.prajavaniLiveFetchEnabled,
                                modifier = Modifier.padding(bottom = 10.dp)
                            )
                        }

                        AnimatedVisibility(
                            visible = settings.showDailyRashiCard && !searchActive && effectiveView != CalendarViewMode.SCHEDULE,
                            enter = fadeIn(tween(220)) + expandVertically(tween(220)),
                            exit = fadeOut(tween(160)) + shrinkVertically(tween(160))
                        ) {
                            DailyRashiBhavishyaCard(
                                date = selectedDate,
                                kannadaMode = settings.kannadaModeEnabled,
                                selectedRashiIndex = settings.selectedRashiIndex,
                                onSelectRashi = { idx ->
                                    onUpdateSettings(settings.copy(selectedRashiIndex = idx))
                                },
                                modifier = Modifier.padding(bottom = 10.dp)
                            )
                        }
                        Spacer(modifier = Modifier.height(104.dp))

                        val relativeLabel = when (ChronoUnit.DAYS.between(today, selectedDate)) {
                            0L -> "Today"
                            1L -> "Tomorrow"
                            -1L -> "Yesterday"
                            else -> selectedDate.format(DateTimeFormatter.ofPattern("EEEE"))
                        }

                        val displayedEvents = remember(
                            visibleEvents, selectedDate, effectiveView, searchActive, searchQuery
                        ) {
                            visibleEvents.filter { event ->
                                val matchesQuery = !searchActive || searchQuery.isBlank() ||
                                    event.title.contains(searchQuery, ignoreCase = true) ||
                                    event.notes.contains(searchQuery, ignoreCase = true) ||
                                    event.location.contains(searchQuery, ignoreCase = true)
                                val matchesDate = when {
                                    searchActive || effectiveView == CalendarViewMode.SCHEDULE -> true
                                    effectiveView == CalendarViewMode.THREE_DAYS ->
                                        event.date in selectedDate..selectedDate.plusDays(2)
                                    else -> event.date == selectedDate
                                }
                                matchesQuery && matchesDate
                            }.sortedWith(compareBy({ it.date }, { it.isCompleted }, { it.startTime }))
                        }

                        val sectionHeader = when {
                            searchActive && searchQuery.isBlank() -> if (settings.kannadaModeEnabled) "ಎಲ್ಲಾ ಕಾರ್ಯಕ್ರಮಗಳು (${KannadaCalendarHelper.toKannadaDigits(displayedEvents.size)})" else "All Events (${displayedEvents.size})"
                            searchActive -> if (settings.kannadaModeEnabled) "ಹುಡುಕಾಟ ಫಲಿತಾಂಶ (${KannadaCalendarHelper.toKannadaDigits(displayedEvents.size)})" else "Matches (${displayedEvents.size})"
                            effectiveView == CalendarViewMode.SCHEDULE -> if (settings.kannadaModeEnabled) "ವೇಳಾಪಟ್ಟಿ (${KannadaCalendarHelper.toKannadaDigits(displayedEvents.size)})" else "Schedule (${displayedEvents.size})"
                            effectiveView == CalendarViewMode.THREE_DAYS -> if (settings.kannadaModeEnabled) "೩-ದಿನಗಳ ಪಟ್ಟಿ" else "3-Day Agenda"
                            settings.kannadaModeEnabled -> "${KannadaCalendarHelper.formatKannadaDate(selectedDate)} • ${KannadaCalendarHelper.getPanchangaTithi(selectedDate)}"
                            else -> "$relativeLabel, ${selectedDate.format(DateTimeFormatter.ofPattern("MMM d"))}"
                        }


                        Spacer(modifier = Modifier.height(8.dp))

                        if (effectiveView == CalendarViewMode.DAY && !searchActive) {
                            DayTimelineView(
                                dayEvents = displayedEvents,
                                layerColors = settings.layerColors,
                                onToggleComplete = { event ->
                                    val idx = events.indexOfFirst { it.id == event.id }
                                    if (idx != -1) {
                                        events[idx] = events[idx].copy(isCompleted = !events[idx].isCompleted)
                                        persistEvents()
                                    }
                                },
                                onClick = { event ->
                                    editingEvent = event
                                    showEditorSheet = true
                                },
                                onDelete = { deleteEventWithUndo(it) },
                                modifier = Modifier.weight(1f)
                            )
                        } else {
                            Crossfade(
                                targetState = displayedEvents.isEmpty(),
                                animationSpec = tween(200),
                                modifier = Modifier.weight(1f),
                                label = "EventListFade"
                            ) { isEmpty ->
                                if (isEmpty) {
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 4.dp, bottom = 96.dp)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 20.dp, vertical = 22.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Surface(
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.secondaryContainer,
                                    modifier = Modifier.size(44.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Default.EventAvailable,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                            modifier = Modifier.size(22.dp)
                                        )
                                    }
                                }
                                Text(
                                    text = if (settings.kannadaModeEnabled) "ಯಾವುದೇ ಕಾರ್ಯಕ್ರಮಗಳಿಲ್ಲ" else "No events scheduled",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Text(
                                    text = if (settings.kannadaModeEnabled) {
                                        "ಹೊಸ ಕಾರ್ಯಕ್ರಮ ಸೇರಿಸಲು + New Event ಒತ್ತಿರಿ"
                                    } else {
                                        "Tap + New Event below or toggle calendar layers"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                    } else {
                                    LazyColumn(
                                userScrollEnabled = false,
                                        modifier = Modifier.fillMaxSize(),
                                        verticalArrangement = Arrangement.spacedBy(10.dp),
                                        contentPadding = PaddingValues(bottom = 88.dp)
                                    ) {
                                        items(displayedEvents, key = { it.id }) { event ->
                                            EventCardItem(
                                                event = event,
                                                layerColor = settings.layerColors[event.layer] ?: event.layer.defaultColor,
                                                showDateBadge = searchActive ||
                                                    effectiveView == CalendarViewMode.SCHEDULE ||
                                                    effectiveView == CalendarViewMode.THREE_DAYS,
                                                onToggleComplete = {
                                                    val idx = events.indexOfFirst { it.id == event.id }
                                                    if (idx != -1) {
                                                        events[idx] = events[idx].copy(isCompleted = !events[idx].isCompleted)
                                                        persistEvents()
                                                    }
                                                },
                                                onClick = {
                                                    editingEvent = event
                                                    showEditorSheet = true
                                                },
                                                onDelete = { deleteEventWithUndo(event) },
                                                modifier = Modifier.animateItem(
                                                    fadeInSpec = tween(220),
                                                    fadeOutSpec = tween(180)
                                                )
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

    if (showEditorSheet) {
        EventEditorBottomSheet(
            initialEvent = editingEvent,
            defaultDate = selectedDate,
            defaultDurationMinutes = settings.defaultDurationMinutes,
            timeFeedbackEnabled = settings.timeFeedbackEnabled,
            layerColors = settings.layerColors,
            onDismiss = { showEditorSheet = false },
            onDelete = editingEvent?.let { target ->
                {
                    showEditorSheet = false
                    deleteEventWithUndo(target)
                }
            },
            onSave = { savedEvent ->
                val existingIdx = events.indexOfFirst { it.id == savedEvent.id }
                if (existingIdx != -1) {
                    events[existingIdx] = savedEvent
                } else {
                    events.add(savedEvent)
                }
                selectedDate = savedEvent.date
                currentMonth = YearMonth.from(savedEvent.date)
                persistEvents()
                showEditorSheet = false
            }
        )
    }

    if (showJumpDateDialog) {
        QuickDateJumpDialog(
            initialDate = selectedDate,
            holidaysEnabled = settings.layerVisibility[CalendarLayer.HOLIDAYS] ?: true,
            onDismiss = { showJumpDateDialog = false },
            onConfirm = { picked ->
                selectedDate = picked
                currentMonth = YearMonth.from(picked)
                showJumpDateDialog = false
            }
        )
    }

    if (showAccountSwitcherDialog) {
        AccountManagerDialog(
            settings = settings,
            onSelectAccount = { acc ->
                onUpdateSettings(settings.copy(activeAccount = acc))
                showAccountSwitcherDialog = false
                scope.launch {
                    snackbarHostState.showSnackbar("Switched to $acc")
                }
            },
            onAddAccount = { email ->
                val updated = (settings.accounts + email).distinct()
                onUpdateSettings(settings.copy(accounts = updated, activeAccount = email))
            },
            onRemoveAccount = { email ->
                if (settings.accounts.size > 1) {
                    val remaining = settings.accounts.filterNot { it == email }
                    val nextActive = if (settings.activeAccount == email) remaining.first() else settings.activeAccount
                    onUpdateSettings(settings.copy(accounts = remaining, activeAccount = nextActive))
                }
            },
            onUpdateAvatarPhoto = { path ->
                onUpdateSettings(settings.copy(avatarPhotoPath = path))
            },
            onDismiss = { showAccountSwitcherDialog = false }
        )
    }

    if (showHelpDialog) {
        AlertDialog(
            onDismissRequest = { showHelpDialog = false },
            shape = RoundedCornerShape(28.dp),
            title = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.HelpOutline,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Text("Help & Feedback", fontWeight = FontWeight.Bold)
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("• Tap your Google avatar in the drawer or top bar to switch accounts or set a profile photo.")
                    Text("• Toggle My calendar, Tasks, Family, Birthdays, or Holidays to filter layers live.")
                    Text("• Timer presets and clock dial adjustments play smooth harmonic audio + strong vibration.")

                    Spacer(modifier = Modifier.height(4.dp))

                    Surface(
                        onClick = {
                            runCatching {
                                context.startActivity(
                                    Intent(Intent.ACTION_VIEW, Uri.parse("https://t.me/Ceoceonru"))
                                )
                            }
                        },
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(CircleShape)
                                    .background(Color(0xFF24A1DE))
                            ) {
                                Icon(
                                    imageVector = Icons.Default.BugReport,
                                    contentDescription = "Telegram Support",
                                    tint = Color.White,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Report Bugs & Feedback",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                                Text(
                                    text = "t.me/Ceoceonru",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            Icon(
                                imageVector = Icons.Default.OpenInNew,
                                contentDescription = "Open Telegram",
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { showHelpDialog = false }) {
                    Text("Close")
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        runCatching {
                            context.startActivity(
                                Intent(Intent.ACTION_VIEW, Uri.parse("https://t.me/Ceoceonru"))
                            )
                        }
                    },
                    shape = CircleShape
                ) {
                    Text("Open Telegram")
                }
            }
        )
    }
}

@Composable
fun AccountManagerDialog(
    settings: AppSettingsState,
    onSelectAccount: (String) -> Unit,
    onAddAccount: (String) -> Unit,
    onRemoveAccount: (String) -> Unit,
    onUpdateAvatarPhoto: (String?) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var newEmail by remember { mutableStateOf("") }

    val imagePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) {
            val savedPath = AppStorage.saveAvatarFromUri(context, uri)
            if (savedPath != null) {
                onUpdateAvatarPhoto(savedPath)
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(28.dp),
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                GoogleAccountAvatar(
                    accountEmail = settings.activeAccount,
                    customPhotoPath = settings.avatarPhotoPath,
                    size = 44.dp
                )
                Column {
                    Text("Google Account", fontWeight = FontWeight.Bold)
                    Text(
                        text = settings.activeAccount,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                // Profile Picture Controls
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilledTonalButton(
                        onClick = { imagePickerLauncher.launch("image/*") },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.PhotoCamera, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(if (settings.avatarPhotoPath == null) "Set Google Photo" else "Change Photo")
                    }
                    if (settings.avatarPhotoPath != null) {
                        OutlinedButton(
                            onClick = { onUpdateAvatarPhoto(null) }
                        ) {
                            Text("Use G Logo")
                        }
                    }
                }

                HorizontalDivider()

                settings.accounts.forEach { acc ->
                    val isActive = acc == settings.activeAccount
                    Surface(
                        onClick = { onSelectAccount(acc) },
                        shape = RoundedCornerShape(14.dp),
                        color = if (isActive) MaterialTheme.colorScheme.primaryContainer
                        else MaterialTheme.colorScheme.surfaceContainerHighest,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(30.dp)
                                    .clip(CircleShape)
                                    .background(Color.White)
                                    .padding(5.dp)
                            ) {
                                GoogleGLogo(modifier = Modifier.fillMaxSize())
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = acc,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = if (isActive) "Active • Google Sync" else "Google",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (isActive) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (isActive) {
                                Icon(
                                    imageVector = Icons.Default.CheckCircle,
                                    contentDescription = "Active",
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            } else if (settings.accounts.size > 1) {
                                IconButton(
                                    onClick = { onRemoveAccount(acc) },
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = "Remove",
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                OutlinedTextField(
                    value = newEmail,
                    onValueChange = { newEmail = it },
                    label = { Text("Add another Google account") },
                    placeholder = { Text("name@gmail.com") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = {
                            if (newEmail.contains("@")) {
                                onAddAccount(newEmail.trim())
                                newEmail = ""
                            }
                        },
                        enabled = newEmail.contains("@"),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.PersonAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Add")
                    }
                    OutlinedButton(
                        onClick = {
                            runCatching {
                                context.startActivity(Intent(Settings.ACTION_ADD_ACCOUNT))
                            }.onFailure {
                                runCatching {
                                    context.startActivity(Intent(Settings.ACTION_SYNC_SETTINGS))
                                }
                            }
                        },
                        modifier = Modifier.weight(1.2f)
                    ) {
                        Text("Device Accounts")
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Close")
            }
        }
    )
}

fun getWeekStart(date: LocalDate, startDay: DayOfWeek): LocalDate {
    val diff = (date.dayOfWeek.value - startDay.value + 7) % 7
    return date.minusDays(diff.toLong())
}

@Composable
fun CalendarNavigationDrawerContent(
    viewMode: CalendarViewMode,
    settings: AppSettingsState,
    refreshSpinCount: Int,
    onSelectViewMode: (CalendarViewMode) -> Unit,
    onRefresh: () -> Unit,
    onAccountClick: () -> Unit,
    onToggleLayer: (CalendarLayer) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenHelp: () -> Unit
) {
    val refreshAngle by animateFloatAsState(
        targetValue = refreshSpinCount * 360f,
        animationSpec = tween(durationMillis = 500, easing = FastOutSlowInEasing),
        label = "RefreshSpin"
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(vertical = 12.dp)
    ) {
        CalendarViewMode.entries.forEach { mode ->
            NavigationDrawerItem(
                icon = { Icon(mode.icon, contentDescription = null) },
                label = { Text(mode.label, fontWeight = if (viewMode == mode) FontWeight.SemiBold else FontWeight.Normal) },
                selected = viewMode == mode,
                onClick = { onSelectViewMode(mode) },
                modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding)
            )
        }

        NavigationDrawerItem(
            icon = {
                Icon(
                    imageVector = Icons.Default.Refresh,
                    contentDescription = null,
                    modifier = Modifier.graphicsLayer { rotationZ = refreshAngle }
                )
            },
            label = { Text("Refresh") },
            selected = false,
            onClick = onRefresh,
            modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding)
        )

        HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp))

        // Interactive Google Account Row with Multi-Color Google "G" Avatar / Custom Photo
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp)
                .clip(RoundedCornerShape(16.dp))
                .clickable(onClick = onAccountClick)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            GoogleAccountAvatar(
                accountEmail = settings.activeAccount,
                customPhotoPath = settings.avatarPhotoPath,
                size = 42.dp
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = settings.activeAccount,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "Google • Tap to switch",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Icon(
                imageVector = Icons.Default.UnfoldMore,
                contentDescription = "Switch account",
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        CalendarLayer.entries.filter { !it.isMoreSection }.forEach { layer ->
            DrawerLayerCheckboxRow(
                label = layer.label,
                checked = settings.layerVisibility[layer] ?: true,
                color = settings.layerColors[layer] ?: layer.defaultColor,
                onToggle = { onToggleLayer(layer) }
            )
        }

        HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp))

        CalendarLayer.entries.filter { it.isMoreSection }.forEach { layer ->
            DrawerLayerCheckboxRow(
                label = layer.label,
                checked = settings.layerVisibility[layer] ?: true,
                color = settings.layerColors[layer] ?: layer.defaultColor,
                onToggle = { onToggleLayer(layer) }
            )
        }

        HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp))

        NavigationDrawerItem(
            icon = { Icon(Icons.Outlined.Settings, contentDescription = null) },
            label = { Text("Settings") },
            selected = false,
            onClick = onOpenSettings,
            modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding)
        )
        NavigationDrawerItem(
            icon = { Icon(Icons.AutoMirrored.Filled.HelpOutline, contentDescription = null) },
            label = { Text("Help & feedback") },
            selected = false,
            onClick = onOpenHelp,
            modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding)
        )
    }
}

@Composable
fun DrawerLayerCheckboxRow(
    label: String,
    checked: Boolean,
    color: Color,
    onToggle: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggle)
            .padding(horizontal = 24.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(20.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(if (checked) color else Color.Transparent)
                .border(2.dp, color, RoundedCornerShape(4.dp))
        ) {
            if (checked) {
                Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(15.dp)
                )
            }
        }
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CalendarSettingsScreen(
    settings: AppSettingsState,
    onUpdateSettings: (AppSettingsState) -> Unit,
    onOpenAccountsManager: () -> Unit,
    onImportGmailEvents: () -> Int,
    onBack: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    var showGeneralDialog by remember { mutableStateOf(false) }
    var showGmailDialog by remember { mutableStateOf(false) }
    var editingLayer by remember { mutableStateOf<CalendarLayer?>(null) }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text("Settings", fontWeight = FontWeight.SemiBold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = {
                        onUpdateSettings(AppSettingsState())
                        scope.launch {
                            snackbarHostState.showSnackbar("Reset settings to defaults")
                        }
                    }) {
                        Icon(Icons.Default.MoreVert, contentDescription = "Reset defaults")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                )
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .padding(innerPadding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
        ) {
            SettingsRowItem(
                title = "General",
                subtitle = "Start week on ${settings.weekStartDay.getDisplayName(TextStyle.FULL, Locale.getDefault())} • ${settings.themeMode.label}",
                onClick = { showGeneralDialog = true }
            )
            SettingsRowItem(
                title = "Events from Gmail",
                subtitle = if (settings.eventsFromGmail) "Enabled for ${settings.activeAccount}" else "Disabled",
                onClick = { showGmailDialog = true }
            )
            SettingsRowItem(
                title = "Manage accounts",
                subtitle = "${settings.accounts.size} account(s) • Active: ${settings.activeAccount}",
                onClick = onOpenAccountsManager
            )

            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onOpenAccountsManager)
                    .padding(horizontal = 24.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                GoogleAccountAvatar(
                    accountEmail = settings.activeAccount,
                    customPhotoPath = settings.avatarPhotoPath,
                    size = 42.dp
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = settings.activeAccount,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Google • Tap to change photo or switch",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Icon(
                    imageVector = Icons.Default.ChevronRight,
                    contentDescription = "Manage accounts",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            CalendarLayer.entries.filter { !it.isMoreSection }.forEach { layer ->
                SettingsLayerColorRow(
                    layer = layer,
                    visible = settings.layerVisibility[layer] ?: true,
                    color = settings.layerColors[layer] ?: layer.defaultColor,
                    onClick = { editingLayer = layer }
                )
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

            Text(
                text = "More",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 10.dp)
            )

            CalendarLayer.entries.filter { it.isMoreSection }.forEach { layer ->
                SettingsLayerColorRow(
                    layer = layer,
                    visible = settings.layerVisibility[layer] ?: true,
                    color = settings.layerColors[layer] ?: layer.defaultColor,
                    onClick = { editingLayer = layer }
                )
            }

            Spacer(modifier = Modifier.height(24.dp))
        
            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

            // SECTION 1: Live OEM Weather Settings
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp)
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.WbSunny,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = "Live OEM Weather Settings",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Show Live OEM Weather", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "Animated 8-phenomenon live sky card",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = settings.showWeatherCard,
                            onCheckedChange = { onUpdateSettings(settings.copy(showWeatherCard = it)) }
                        )
                    }

                    var showSettingsLocationSearch by remember { mutableStateOf(false) }
                            if (showSettingsLocationSearch) {
                                WeatherLocationSearchDialog(
                                    kannadaMode = settings.kannadaModeEnabled,
                                    usingCustomLocation = settings.weatherUseCustomLocation,
                                    onDismiss = { showSettingsLocationSearch = false },
                                    onUseCurrentLocation = {
                                        onUpdateSettings(
                                            settings.copy(
                                                weatherUseCustomLocation = false,
                                                weatherCustomNameEn = "",
                                                weatherCustomNameKn = "",
                                                weatherCustomLat = 0.0,
                                                weatherCustomLon = 0.0
                                            )
                                        )
                                    },
                                    onSelectLocation = { loc ->
                                        val label = loc.displayLabel()
                                        onUpdateSettings(
                                            settings.copy(
                                                weatherUseCustomLocation = true,
                                                weatherCustomNameEn = label,
                                                weatherCustomNameKn = label,
                                                weatherCustomLat = loc.latitude,
                                                weatherCustomLon = loc.longitude
                                            )
                                        )
                                    }
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Weather Location", style = MaterialTheme.typography.bodyMedium)
                                    Text(
                                        text = if (settings.weatherUseCustomLocation && settings.weatherCustomNameEn.isNotBlank()) {
                                            settings.weatherCustomNameEn
                                        } else {
                                            "Current Live GPS Location (Auto)"
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                FilterChip(
                                    selected = true,
                                    onClick = { showSettingsLocationSearch = true },
                                    label = {
                                        Text(
                                            text = if (settings.weatherUseCustomLocation) "Search / GPS" else "Live GPS • Search",
                                            style = MaterialTheme.typography.labelSmall
                                        )
                                    }
                                )
                            }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Temperature Unit", style = MaterialTheme.typography.bodyMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = !settings.weatherUseFahrenheit,
                                onClick = { onUpdateSettings(settings.copy(weatherUseFahrenheit = false)) },
                                label = { Text("°C", style = MaterialTheme.typography.labelMedium) }
                            )
                            FilterChip(
                                selected = settings.weatherUseFahrenheit,
                                onClick = { onUpdateSettings(settings.copy(weatherUseFahrenheit = true)) },
                                label = { Text("°F", style = MaterialTheme.typography.labelMedium) }
                            )
                        }
                    }
                }
            }

            // SECTION 2: Daily Panchanga (ಪಂಚಾಂಗ) Settings
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp)
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Brightness7,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = "Daily Panchanga (ಪಂಚಾಂಗ) Settings",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.secondary
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Show Daily Panchanga", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "Tithi, Nakshatra, Yoga, Karana & symbols",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = settings.showPanchangaCard,
                            onCheckedChange = { onUpdateSettings(settings.copy(showPanchangaCard = it)) }
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Auto-Expand Muhurta & Rahu Kala", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "Keep Abhijit, Rahu & Yamaganda timings open",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = settings.panchangaAutoExpand,
                            onCheckedChange = { onUpdateSettings(settings.copy(panchangaAutoExpand = it)) }
                        )
                    }
                }
            }

            // SECTION 3: Prajavani Daily Quote (ನುಡಿಮುತ್ತು) Settings
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp)
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.FormatQuote,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = "Prajavani Daily Quote Settings",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.tertiary
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Show Prajavani Daily Quote", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "Separate Kannada Nudimuttu quote section",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = settings.showPrajavaniQuoteCard,
                            onCheckedChange = { onUpdateSettings(settings.copy(showPrajavaniQuoteCard = it)) }
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Live Prajavani Grep Sync", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "Fetch live daily quote from prajavani.net",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = settings.prajavaniLiveFetchEnabled,
                            onCheckedChange = { onUpdateSettings(settings.copy(prajavaniLiveFetchEnabled = it)) }
                        )
                    }
                }
            }

                    // SECTION 4: Daily Rashi Bhavishya (ರಾಶಿ ಭವಿಷ್ಯ) Settings
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                RashiVectorSymbol(
                                    rashiIndex = settings.selectedRashiIndex,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = "Daily Rashi Bhavishya Settings",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Show Daily Rashi Bhavishya", style = MaterialTheme.typography.bodyMedium)
                                    Text(
                                        "12 Rashis with custom symbols & daily forecast",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Switch(
                                    checked = settings.showDailyRashiCard,
                                    onCheckedChange = { onUpdateSettings(settings.copy(showDailyRashiCard = it)) }
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Selected Rashi", style = MaterialTheme.typography.bodyMedium)
                                val rashiList = DailyRashiRepository.allRashis
                                val curRashi = rashiList[settings.selectedRashiIndex.coerceIn(0, rashiList.lastIndex)]
                                FilterChip(
                                    selected = true,
                                    onClick = {
                                        val nextRashi = (curRashi.index + 1) % rashiList.size
                                        onUpdateSettings(settings.copy(selectedRashiIndex = nextRashi))
                                    },
                                    leadingIcon = {
                                        RashiVectorSymbol(
                                            rashiIndex = curRashi.index,
                                            tint = curRashi.accentColor,
                                            modifier = Modifier.size(14.dp)
                                        )
                                    },
                                    label = {
                                        Text(
                                            text = "${curRashi.nameEn} (${curRashi.nameKn})",
                                            style = MaterialTheme.typography.labelSmall
                                        )
                                    }
                                )
                            }
                        }
                    }
}
    }

    if (showGeneralDialog) {
        AlertDialog(
            onDismissRequest = { showGeneralDialog = false },
            title = { Text("General") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Text("Start of the week", style = MaterialTheme.typography.labelLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(DayOfWeek.SUNDAY, DayOfWeek.MONDAY, DayOfWeek.SATURDAY).forEach { day ->
                            FilterChip(
                                selected = settings.weekStartDay == day,
                                onClick = { onUpdateSettings(settings.copy(weekStartDay = day)) },
                                label = { Text(day.getDisplayName(TextStyle.SHORT, Locale.getDefault())) }
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Show week numbers", style = MaterialTheme.typography.bodyMedium)
                        Switch(
                            checked = settings.showWeekNumbers,
                            onCheckedChange = { onUpdateSettings(settings.copy(showWeekNumbers = it)) }
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Holiday descriptions", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "Show detailed significance & traditions on holiday cards",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = settings.showHolidayDescriptions,
                            onCheckedChange = { onUpdateSettings(settings.copy(showHolidayDescriptions = it)) }
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Kannada Calendar (ಕನ್ನಡ ಕ್ಯಾಲೆಂಡರ್)", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "Show Kannada numerals, Masa, Tithi & bilingual holidays",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = settings.kannadaModeEnabled,
                            onCheckedChange = { onUpdateSettings(settings.copy(kannadaModeEnabled = it)) }
                        )
                    }


                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Timer chime & strong vibration", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "Smooth harmonic chime + haptics on timer & clock dial",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = settings.timeFeedbackEnabled,
                            onCheckedChange = { onUpdateSettings(settings.copy(timeFeedbackEnabled = it)) }
                        )
                    }

                    Text("Default event duration", style = MaterialTheme.typography.labelLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(30, 60, 90).forEach { mins ->
                            FilterChip(
                                selected = settings.defaultDurationMinutes == mins,
                                onClick = { onUpdateSettings(settings.copy(defaultDurationMinutes = mins)) },
                                label = { Text("${mins}m") }
                            )
                        }
                    }

                    Text("Theme", style = MaterialTheme.typography.labelLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AppThemeMode.entries.forEach { mode ->
                            FilterChip(
                                selected = settings.themeMode == mode,
                                onClick = { onUpdateSettings(settings.copy(themeMode = mode)) },
                                label = { Text(mode.label.substringBefore(" ")) }
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showGeneralDialog = false }) { Text("Done") }
            }
        )
    }

    if (showGmailDialog) {
        AlertDialog(
            onDismissRequest = { showGmailDialog = false },
            title = { Text("Events from Gmail") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = settings.activeAccount,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Show events from Gmail", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "Automatically add flight, delivery, and exam dates from Gmail",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = settings.eventsFromGmail,
                            onCheckedChange = { onUpdateSettings(settings.copy(eventsFromGmail = it)) }
                        )
                    }
                    Button(
                        onClick = {
                            val count = onImportGmailEvents()
                            showGmailDialog = false
                            scope.launch {
                                snackbarHostState.showSnackbar(
                                    if (count > 0) "Synced $count new event(s) from Gmail"
                                    else "All Gmail events are already synced"
                                )
                            }
                        },
                        enabled = settings.eventsFromGmail,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.Sync, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Sync Gmail Events Now")
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showGmailDialog = false }) { Text("Close") }
            }
        )
    }

    editingLayer?.let { layer ->
        val isVisible = settings.layerVisibility[layer] ?: true
        val currentColor = settings.layerColors[layer] ?: layer.defaultColor
        val palette = listOf(
            Color(0xFF4CAF50), Color(0xFF5C85D6), Color(0xFFFBC02D),
            Color(0xFF26A69A), Color(0xFFE53935), Color(0xFF8E24AA),
            Color(0xFFFB8C00), Color(0xFF00ACC1)
        )

        AlertDialog(
            onDismissRequest = { editingLayer = null },
            title = { Text(layer.label) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Show in calendar", style = MaterialTheme.typography.bodyLarge)
                        Switch(
                            checked = isVisible,
                            onCheckedChange = { checked ->
                                val updatedVis = settings.layerVisibility.toMutableMap().apply {
                                    put(layer, checked)
                                }
                                onUpdateSettings(settings.copy(layerVisibility = updatedVis))
                            }
                        )
                    }

                    if (layer == CalendarLayer.HOLIDAYS) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Show holiday descriptions", style = MaterialTheme.typography.bodyLarge)
                                Text(
                                    "Display importance & traditions under holiday title",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = settings.showHolidayDescriptions,
                                onCheckedChange = { enabled ->
                                    onUpdateSettings(settings.copy(showHolidayDescriptions = enabled))
                                }
                            )
                        }

                    HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp))

                    // SECTION 1: Live OEM Weather Settings
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.WbSunny,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = "Live OEM Weather Settings",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Show Live OEM Weather", style = MaterialTheme.typography.bodyMedium)
                                    Text(
                                        "Animated 8-phenomenon live sky card",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Switch(
                                    checked = settings.showWeatherCard,
                                    onCheckedChange = { onUpdateSettings(settings.copy(showWeatherCard = it)) }
                                )
                            }

                            var showSettingsLocationSearch by remember { mutableStateOf(false) }
                            if (showSettingsLocationSearch) {
                                WeatherLocationSearchDialog(
                                    kannadaMode = settings.kannadaModeEnabled,
                                    usingCustomLocation = settings.weatherUseCustomLocation,
                                    onDismiss = { showSettingsLocationSearch = false },
                                    onUseCurrentLocation = {
                                        onUpdateSettings(
                                            settings.copy(
                                                weatherUseCustomLocation = false,
                                                weatherCustomNameEn = "",
                                                weatherCustomNameKn = "",
                                                weatherCustomLat = 0.0,
                                                weatherCustomLon = 0.0
                                            )
                                        )
                                    },
                                    onSelectLocation = { loc ->
                                        val label = loc.displayLabel()
                                        onUpdateSettings(
                                            settings.copy(
                                                weatherUseCustomLocation = true,
                                                weatherCustomNameEn = label,
                                                weatherCustomNameKn = label,
                                                weatherCustomLat = loc.latitude,
                                                weatherCustomLon = loc.longitude
                                            )
                                        )
                                    }
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Weather Location", style = MaterialTheme.typography.bodyMedium)
                                    Text(
                                        text = if (settings.weatherUseCustomLocation && settings.weatherCustomNameEn.isNotBlank()) {
                                            settings.weatherCustomNameEn
                                        } else {
                                            "Current Live GPS Location (Auto)"
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                FilterChip(
                                    selected = true,
                                    onClick = { showSettingsLocationSearch = true },
                                    label = {
                                        Text(
                                            text = if (settings.weatherUseCustomLocation) "Search / GPS" else "Live GPS • Search",
                                            style = MaterialTheme.typography.labelSmall
                                        )
                                    }
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Temperature Unit", style = MaterialTheme.typography.bodyMedium)
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    FilterChip(
                                        selected = !settings.weatherUseFahrenheit,
                                        onClick = { onUpdateSettings(settings.copy(weatherUseFahrenheit = false)) },
                                        label = { Text("°C", style = MaterialTheme.typography.labelSmall) }
                                    )
                                    FilterChip(
                                        selected = settings.weatherUseFahrenheit,
                                        onClick = { onUpdateSettings(settings.copy(weatherUseFahrenheit = true)) },
                                        label = { Text("°F", style = MaterialTheme.typography.labelSmall) }
                                    )
                                }
                            }
                        }
                    }

                    // SECTION 2: Daily Panchanga (ಪಂಚಾಂಗ) Settings
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Brightness7,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.secondary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = "Daily Panchanga (ಪಂಚಾಂಗ) Settings",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.secondary
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Show Daily Panchanga", style = MaterialTheme.typography.bodyMedium)
                                    Text(
                                        "Tithi, Nakshatra, Yoga, Karana & symbols",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Switch(
                                    checked = settings.showPanchangaCard,
                                    onCheckedChange = { onUpdateSettings(settings.copy(showPanchangaCard = it)) }
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Auto-Expand Muhurta & Rahu Kala", style = MaterialTheme.typography.bodyMedium)
                                    Text(
                                        "Keep Abhijit, Rahu & Yamaganda timings open",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Switch(
                                    checked = settings.panchangaAutoExpand,
                                    onCheckedChange = { onUpdateSettings(settings.copy(panchangaAutoExpand = it)) }
                                )
                            }
                        }
                    }

                    // SECTION 3: Prajavani Daily Quote (ನುಡಿಮುತ್ತು) Settings
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.FormatQuote,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.tertiary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = "Prajavani Daily Quote Settings",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.tertiary
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Show Prajavani Daily Quote", style = MaterialTheme.typography.bodyMedium)
                                    Text(
                                        "Separate Kannada Nudimuttu quote section",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Switch(
                                    checked = settings.showPrajavaniQuoteCard,
                                    onCheckedChange = { onUpdateSettings(settings.copy(showPrajavaniQuoteCard = it)) }
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Live Prajavani Grep Sync", style = MaterialTheme.typography.bodyMedium)
                                    Text(
                                        "Fetch live daily quote from prajavani.net",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Switch(
                                    checked = settings.prajavaniLiveFetchEnabled,
                                    onCheckedChange = { onUpdateSettings(settings.copy(prajavaniLiveFetchEnabled = it)) }
                                )
                            }
                        }
                    }
                    }

                    Text("Calendar color", style = MaterialTheme.typography.labelLarge)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        palette.forEach { swatch ->
                            val selected = swatch.toArgb() == currentColor.toArgb()
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(32.dp)
                                    .clip(CircleShape)
                                    .background(swatch)
                                    .clickable {
                                        val updatedColors = settings.layerColors.toMutableMap().apply {
                                            put(layer, swatch)
                                        }
                                        onUpdateSettings(settings.copy(layerColors = updatedColors))
                                    }
                            ) {
                                if (selected) {
                                    Icon(
                                        imageVector = Icons.Default.Check,
                                        contentDescription = null,
                                        tint = Color.White,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { editingLayer = null }) { Text("Done") }
            }
        )
    }
}

@Composable
fun SettingsRowItem(
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 24.dp, vertical = 16.dp)
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface
        )
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
fun SettingsLayerColorRow(
    layer: CalendarLayer,
    visible: Boolean,
    color: Color,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 24.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        Box(
            modifier = Modifier
                .size(20.dp)
                .clip(CircleShape)
                .background(if (visible) color else color.copy(alpha = 0.25f))
                .border(1.5.dp, color, CircleShape)
        )
        Text(
            text = layer.label,
            style = MaterialTheme.typography.bodyLarge,
            color = if (visible) MaterialTheme.colorScheme.onSurface
            else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f)
        )
        if (!visible) {
            Text(
                text = "Hidden",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
fun DayTimelineView(
    dayEvents: List<CalendarEvent>,
    layerColors: Map<CalendarLayer, Color>,
    onToggleComplete: (CalendarEvent) -> Unit,
    onClick: (CalendarEvent) -> Unit,
    onDelete: (CalendarEvent) -> Unit,
    modifier: Modifier = Modifier
) {
    val hours = remember { (6..22).toList() }
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(bottom = 88.dp)
    ) {
        items(hours) { hour ->
            val hourLabel = LocalTime.of(hour, 0).format(DateTimeFormatter.ofPattern("hh a"))
            val matching = dayEvents.filter { ev ->
                ev.startTime.startsWith(hourLabel.take(2)) && ev.startTime.endsWith(hourLabel.takeLast(2))
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top
            ) {
                Text(
                    text = hourLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .width(54.dp)
                        .padding(top = 6.dp)
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                    matching.forEach { ev ->
                        EventCardItem(
                            event = ev,
                            layerColor = layerColors[ev.layer] ?: ev.layer.defaultColor,
                            showDateBadge = false,
                            onToggleComplete = { onToggleComplete(ev) },
                            onClick = { onClick(ev) },
                            onDelete = { onDelete(ev) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun Md3DockedSearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
    onBack: () -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier
) {
    val focusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    var appeared by remember { mutableStateOf(false) }

    // Smoothly rotate leading arrow in as pill expands, and request IME focus AFTER morph completes
    val arrowRotation by animateFloatAsState(
        targetValue = if (appeared) 0f else 75f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "SearchBackRotation"
    )

    LaunchedEffect(Unit) {
        appeared = true
        // Wait for TopBar morph & calendar collapse to settle so IME keyboard doesn't stutter the animation
        delay(240)
        runCatching { focusRequester.requestFocus() }
    }

    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        tonalElevation = 2.dp,
        modifier = modifier
            .fillMaxWidth()
            .height(52.dp)
            .border(
                width = 1.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
                shape = CircleShape
            )
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = {
                    focusManager.clearFocus()
                    onBack()
                },
                modifier = Modifier.size(40.dp)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Back",
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.graphicsLayer {
                        rotationZ = arrowRotation
                    }
                )
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 6.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                androidx.compose.animation.AnimatedVisibility(
                    visible = query.isEmpty(),
                    enter = fadeIn(tween(160)),
                    exit = fadeOut(tween(100))
                ) {
                    Text(
                        text = "Search events, notes, places…",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(
                        color = MaterialTheme.colorScheme.onSurface
                    ),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester)
                )
            }

            AnimatedVisibility(
                visible = query.isNotEmpty(),
                enter = fadeIn(tween(160)) + scaleIn(tween(180), initialScale = 0.75f),
                exit = fadeOut(tween(120)) + scaleOut(tween(140), targetScale = 0.75f)
            ) {
                IconButton(
                    onClick = onClear,
                    modifier = Modifier.size(40.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Clear query",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
fun QuickDateJumpDialog(
    initialDate: LocalDate,
    holidaysEnabled: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (LocalDate) -> Unit
) {
    var pickedYear by remember { mutableIntStateOf(initialDate.year) }
    var pickedMonth by remember { mutableIntStateOf(initialDate.monthValue) }
    var pickedDay by remember { mutableIntStateOf(initialDate.dayOfMonth) }

    val years = remember { (2020..2035).toList() }
    val yearListState = rememberLazyListState(
        initialFirstVisibleItemIndex = (pickedYear - 2020 - 1).coerceAtLeast(0)
    )

    val maxDaysInMonth = YearMonth.of(pickedYear, pickedMonth).lengthOfMonth()
    if (pickedDay > maxDaysInMonth) {
        pickedDay = maxDaysInMonth
    }
    val previewDate = LocalDate.of(pickedYear, pickedMonth, pickedDay)
    val previewHoliday = if (holidaysEnabled) HolidayRepository.getHoliday(previewDate) else null

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(28.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        title = {
            Column {
                Text(
                    text = "Select Date",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = previewDate.format(DateTimeFormatter.ofPattern("EEE, dd MMM yyyy")),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                if (previewHoliday != null) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = previewHoliday.title,
                        style = MaterialTheme.typography.labelMedium,
                        color = previewHoliday.symbol.accentColor,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Year",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    LazyRow(
                        state = yearListState,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(years) { year ->
                            val selected = year == pickedYear
                            Surface(
                                onClick = { pickedYear = year },
                                shape = CircleShape,
                                color = if (selected) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.surfaceContainerHighest
                            ) {
                                Text(
                                    text = year.toString(),
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (selected) MaterialTheme.colorScheme.onPrimary
                                    else MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                                )
                            }
                        }
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Month",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    val months = Month.entries
                    for (row in 0 until 3) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            for (col in 0 until 4) {
                                val m = months[row * 4 + col]
                                val selected = m.value == pickedMonth
                                Surface(
                                    onClick = { pickedMonth = m.value },
                                    shape = RoundedCornerShape(12.dp),
                                    color = if (selected) MaterialTheme.colorScheme.primaryContainer
                                    else MaterialTheme.colorScheme.surfaceContainer,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text(
                                        text = m.getDisplayName(TextStyle.SHORT, Locale.getDefault()),
                                        textAlign = TextAlign.Center,
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                        color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
                                        else MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.padding(vertical = 10.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Day",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    LazyRow(
                        state = rememberLazyListState(
                            initialFirstVisibleItemIndex = (pickedDay - 3).coerceAtLeast(0)
                        ),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items((1..maxDaysInMonth).toList()) { day ->
                            val selected = day == pickedDay
                            val dateItem = LocalDate.of(pickedYear, pickedMonth, day)
                            val isHol = holidaysEnabled && HolidayRepository.getHoliday(dateItem) != null
                            Surface(
                                onClick = { pickedDay = day },
                                shape = CircleShape,
                                color = when {
                                    selected -> MaterialTheme.colorScheme.primary
                                    isHol -> MaterialTheme.colorScheme.tertiaryContainer
                                    else -> MaterialTheme.colorScheme.surfaceContainer
                                },
                                modifier = Modifier.size(38.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        text = day.toString(),
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = if (selected || isHol) FontWeight.Bold else FontWeight.Normal,
                                        color = when {
                                            selected -> MaterialTheme.colorScheme.onPrimary
                                            isHol -> MaterialTheme.colorScheme.onTertiaryContainer
                                            else -> MaterialTheme.colorScheme.onSurface
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(previewDate) },
                shape = CircleShape
            ) {
                Text("Go to Date")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}


data class DailyPanchangaInfo(
    val samvatsaraKn: String,
    val samvatsaraEn: String,
    val masaKn: String,
    val masaEn: String,
    val varaKn: String,
    val varaEn: String,
    val pakshaKn: String,
    val pakshaEn: String,
    val tithiKn: String,
    val tithiEn: String,
    val nakshatraKn: String,
    val nakshatraEn: String,
    val yogaKn: String,
    val yogaEn: String,
    val karanaKn: String,
    val karanaEn: String,
    val rahuKala: String,
    val yamaganda: String,
    val gulikaKala: String,
    val abhijitMuhurta: String
)

object PanchangaCalculator {
    private val tithisKn = listOf(
        "ಪಾಡ್ಯ", "ಬಿದಿಗೆ", "ತದಿಗೆ", "ಚೌತಿ", "ಪಂಚಮಿ",
        "ಷಷ್ಠಿ", "ಸಪ್ತಮಿ", "ಅಷ್ಟಮಿ", "ನವಮಿ", "ದಶಮಿ",
        "ಏಕಾದಶಿ", "ದ್ವಾದಶಿ", "ತ್ರಯೋದಶಿ", "ಚತುರ್ದಶಿ"
    )
    private val tithisEn = listOf(
        "Pratipada", "Dwitiya", "Tritiya", "Chaturthi", "Panchami",
        "Shashthi", "Saptami", "Ashtami", "Navami", "Dashami",
        "Ekadashi", "Dwadashi", "Trayodashi", "Chaturdashi"
    )

    private val nakshatrasKn = listOf(
        "ಅಶ್ವಿನಿ", "ಭರಣಿ", "ಕೃತ್ತಿಕಾ", "ರೋಹಿಣಿ", "ಮೃಗಶಿರ", "ಆರ್ದ್ರಾ",
        "ಪುನರ್ವಸು", "ಪುಷ್ಯ", "ಆಶ್ಲೇಷ", "ಮಘ", "ಪೂರ್ವ ಫಲ್ಗುಣಿ", "ಉತ್ತರ ಫಲ್ಗುಣಿ",
        "ಹಸ್ತ", "ಚಿತ್ತಾ", "ಸ್ವಾತಿ", "ವಿಶಾಖ", "ಅನುರಾಧ", "ಜ್ಯೇಷ್ಠ",
        "ಮೂಲ", "ಪೂರ್ವಾಷಾಢ", "ಉತ್ತರಾಷಾಢ", "ಶ್ರವಣ", "ಧನಿಷ್ಠ", "ಶತಭಿಷ",
        "ಪೂರ್ವಾಭಾದ್ರ", "ಉತ್ತರಾಭಾದ್ರ", "ರೇವತಿ"
    )
    private val nakshatrasEn = listOf(
        "Ashwini", "Bharani", "Krittika", "Rohini", "Mrigashira", "Ardra",
        "Punarvasu", "Pushya", "Ashlesha", "Magha", "Purva Phalguni", "Uttara Phalguni",
        "Hasta", "Chitra", "Swati", "Vishakha", "Anuradha", "Jyeshtha",
        "Mula", "Purva Ashadha", "Uttara Ashadha", "Shravana", "Dhanishta", "Shatabhisha",
        "Purva Bhadrapada", "Uttara Bhadrapada", "Revati"
    )

    private val yogasKn = listOf(
        "ವಿಷ್ಕಂಭ", "ಪ್ರೀತಿ", "ಆಯುಷ್ಮಾನ್", "ಸೌಭಾಗ್ಯ", "ಶೋಭನ", "ಅತಿಗಂಡ",
        "ಸುಕರ್ಮ", "ಧೃತಿ", "ಶೂಲ", "ಗಂಡ", "ವೃದ್ಧಿ", "ಧ್ರುವ",
        "ವ್ಯಾಘಾತ", "ಹರ್ಷಣ", "ವಜ್ರ", "ಸಿದ್ಧಿ", "ವ್ಯತೀಪಾತ", "ವರೀಯಾನ್",
        "ಪರಿಘ", "ಶಿವ", "ಸಿದ್ಧ", "ಸಾಧ್ಯ", "ಶುಭ", "ಶುಕ್ಲ",
        "ಬ್ರಹ್ಮ", "ಐಂದ್ರ", "ವೈಧೃತಿ"
    )
    private val yogasEn = listOf(
        "Vishkambha", "Priti", "Ayushman", "Saubhagya", "Shobhana", "Atiganda",
        "Sukarma", "Dhriti", "Shula", "Ganda", "Vriddhi", "Dhruva",
        "Vyaghata", "Harshana", "Vajra", "Siddhi", "Vyatipata", "Variyan",
        "Parigha", "Shiva", "Siddha", "Sadhya", "Shubha", "Shukla",
        "Brahma", "Indra", "Vaidhriti"
    )

    private val karanasKn = listOf(
        "ಬವ", "ಬಾಲವ", "ಕೌಲವ", "ತೈತಿಲ", "ಗರಜ", "ವಣಿಜ", "ವಿಷ್ಟಿ (ಭದ್ರ)"
    )
    private val karanasEn = listOf(
        "Bava", "Balava", "Kaulava", "Taitila", "Garaja", "Vanija", "Vishti (Bhadra)"
    )

    fun compute(date: LocalDate): DailyPanchangaInfo {
        val isParabhava = date.year == 2026 || (date.year == 2027 && date.monthValue <= 3)
        val samvatsaraKn = if (isParabhava) "ಪರಾಭವ ಸಂವತ್ಸರ" else "ಪ್ಲವಂಗ ಸಂವತ್ಸರ"
        val samvatsaraEn = if (isParabhava) "Parabhava Samvatsara" else "Plavanga Samvatsara"

        val (masaKn, masaEn) = when (date.monthValue) {
            1 -> "ಪುಷ್ಯ / ಮಾಘ" to "Pushya / Magha"
            2 -> "ಮಾಘ / ಫಾಲ್ಗುಣ" to "Magha / Phalguna"
            3 -> "ಫಾಲ್ಗುಣ / ಚೈತ್ರ" to "Phalguna / Chaitra"
            4 -> "ಚೈತ್ರ / ವೈಶಾಖ" to "Chaitra / Vaishakha"
            5 -> "ವೈಶಾಖ / ಜ್ಯೇಷ್ಠ" to "Vaishakha / Jyeshtha"
            6 -> "ಜ್ಯೇಷ್ಠ / ಆಷಾಢ" to "Jyeshtha / Ashadha"
            7 -> "ಆಷಾಢ / ಶ್ರಾವಣ" to "Ashadha / Shravana"
            8 -> "ಶ್ರಾವಣ / ಭಾದ್ರಪದ" to "Shravana / Bhadrapada"
            9 -> "ಭಾದ್ರಪದ / ಆಶ್ವಯುಜ" to "Bhadrapada / Ashwayuja"
            10 -> "ಆಶ್ವಯುಜ / ಕಾರ್ತಿಕ" to "Ashwayuja / Kartika"
            11 -> "ಕಾರ್ತಿಕ / ಮಾರ್ಗಶಿರ" to "Kartika / Margashira"
            else -> "ಮಾರ್ಗಶಿರ / ಪುಷ್ಯ" to "Margashira / Pushya"
        }

        val (varaKn, varaEn) = when (date.dayOfWeek) {
            DayOfWeek.SUNDAY -> "ಭಾನುವಾರ (ರವಿ ವಾರ)" to "Sunday (Ravi Vara)"
            DayOfWeek.MONDAY -> "ಸೋಮವಾರ (ಇಂದು ವಾರ)" to "Monday (Soma Vara)"
            DayOfWeek.TUESDAY -> "ಮಂಗಳವಾರ (ಕುಜ ವಾರ)" to "Tuesday (Mangala Vara)"
            DayOfWeek.WEDNESDAY -> "ಬುಧವಾರ (ಸೌಮ್ಯ ವಾರ)" to "Wednesday (Budha Vara)"
            DayOfWeek.THURSDAY -> "ಗುರುವಾರ (ಬೃಹಸ್ಪತಿ ವಾರ)" to "Thursday (Guru Vara)"
            DayOfWeek.FRIDAY -> "ಶುಕ್ರವಾರ (ಭೃಗು ವಾರ)" to "Friday (Shukra Vara)"
            DayOfWeek.SATURDAY -> "ಶನಿವಾರ (ಮಂದ ವಾರ)" to "Saturday (Shani Vara)"
        }

        // Reference New Moon: Dec 9, 2026 (Margashira Amavasya)
        val refNewMoon = LocalDate.of(2026, 12, 9)
        val daysSince = ChronoUnit.DAYS.between(refNewMoon, date)
        val lunarDay = (((daysSince % 29.530588).let { if (it < 0) it + 29.530588 else it }).toInt() % 30) + 1

        val pakshaKn = if (lunarDay <= 15) "ಶುಕ್ಲ ಪಕ್ಷ" else "ಕೃಷ್ಣ ಪಕ್ಷ"
        val pakshaEn = if (lunarDay <= 15) "Shukla Paksha" else "Krishna Paksha"

        val tithiIndex = if (lunarDay <= 15) lunarDay else lunarDay - 15
        val tithiKn = if (tithiIndex == 15) {
            if (lunarDay == 15) "ಹುಣ್ಣಿಮೆ (ಪೌರ್ಣಮಿ)" else "ಅಮಾವಾಸ್ಯೆ"
        } else tithisKn[(tithiIndex - 1).coerceIn(0, 13)]

        val tithiEn = if (tithiIndex == 15) {
            if (lunarDay == 15) "Purnima (Full Moon)" else "Amavasya (New Moon)"
        } else tithisEn[(tithiIndex - 1).coerceIn(0, 13)]

        // Reference Nakshatra & Yoga progression (27-day sidereal cycle)
        val siderealIdx = (((daysSince + 22) % 27).let { if (it < 0) it + 27 else it }).toInt() % 27
        val yogaIdx = (((daysSince + 13) % 27).let { if (it < 0) it + 27 else it }).toInt() % 27
        val karanaIdx = (((daysSince * 2) % 7).let { if (it < 0) it + 7 else it }).toInt() % 7

        val (rahu, yama, gulika) = when (date.dayOfWeek) {
            DayOfWeek.SUNDAY -> Triple("04:30 PM – 06:00 PM", "12:00 PM – 01:30 PM", "03:00 PM – 04:30 PM")
            DayOfWeek.MONDAY -> Triple("07:30 AM – 09:00 AM", "10:30 AM – 12:00 PM", "01:30 PM – 03:00 PM")
            DayOfWeek.TUESDAY -> Triple("03:00 PM – 04:30 PM", "09:00 AM – 10:30 AM", "12:00 PM – 01:30 PM")
            DayOfWeek.WEDNESDAY -> Triple("12:00 PM – 01:30 PM", "07:30 AM – 09:00 AM", "10:30 AM – 12:00 PM")
            DayOfWeek.THURSDAY -> Triple("01:30 PM – 03:00 PM", "06:00 AM – 07:30 AM", "09:00 AM – 10:30 AM")
            DayOfWeek.FRIDAY -> Triple("10:30 AM – 12:00 PM", "03:00 PM – 04:30 PM", "07:30 AM – 09:00 AM")
            DayOfWeek.SATURDAY -> Triple("09:00 AM – 10:30 AM", "01:30 PM – 03:00 PM", "06:00 AM – 07:30 AM")
        }

        val abhijit = if (date.dayOfWeek == DayOfWeek.WEDNESDAY) {
            "11:52 AM – 12:38 PM (Avoid travel)"
        } else {
            "11:52 AM – 12:38 PM"
        }

        return DailyPanchangaInfo(
            samvatsaraKn = samvatsaraKn,
            samvatsaraEn = samvatsaraEn,
            masaKn = masaKn,
            masaEn = masaEn,
            varaKn = varaKn,
            varaEn = varaEn,
            pakshaKn = pakshaKn,
            pakshaEn = pakshaEn,
            tithiKn = tithiKn,
            tithiEn = tithiEn,
            nakshatraKn = nakshatrasKn[siderealIdx],
            nakshatraEn = nakshatrasEn[siderealIdx],
            yogaKn = yogasKn[yogaIdx],
            yogaEn = yogasEn[yogaIdx],
            karanaKn = karanasKn[karanaIdx],
            karanaEn = karanasEn[karanaIdx],
            rahuKala = rahu,
            yamaganda = yama,
            gulikaKala = gulika,
            abhijitMuhurta = abhijit
        )
    }
}

data class PanchangaVisualTheme(
    val icon: ImageVector,
    val badgeSymbol: String,
    val accentColor: Color
)

private fun resolvePanchangaVisual(panchanga: DailyPanchangaInfo, darkTheme: Boolean): PanchangaVisualTheme {
    return when {
        panchanga.tithiEn.startsWith("Purnima") -> PanchangaVisualTheme(
            icon = Icons.Default.Brightness7,
            badgeSymbol = "🌕",
            accentColor = if (darkTheme) Color(0xFFFFD54F) else Color(0xFFF57F17)
        )
        panchanga.tithiEn.startsWith("Amavasya") -> PanchangaVisualTheme(
            icon = Icons.Default.NightsStay,
            badgeSymbol = "🌑",
            accentColor = if (darkTheme) Color(0xFFB39DDB) else Color(0xFF512DA8)
        )
        panchanga.tithiEn == "Ekadashi" -> PanchangaVisualTheme(
            icon = Icons.Default.AutoAwesome,
            badgeSymbol = "🪔",
            accentColor = if (darkTheme) Color(0xFFFFB74D) else Color(0xFFE65100)
        )
        panchanga.pakshaEn.startsWith("Shukla") -> PanchangaVisualTheme(
            icon = Icons.Default.WbSunny,
            badgeSymbol = "🌒",
            accentColor = if (darkTheme) Color(0xFFFFCA28) else Color(0xFFEF6C00)
        )
        else -> PanchangaVisualTheme(
            icon = Icons.Default.DarkMode,
            badgeSymbol = "🌘",
            accentColor = if (darkTheme) Color(0xFF80DEEA) else Color(0xFF00838F)
        )
    }
}



data class WeatherPhenomenon(
    val ordinal: Int,
    val titleEn: String,
    val titleKn: String,
    val emoji: String,
    val skyTopDark: Color,
    val skyBottomDark: Color,
    val skyTopLight: Color,
    val skyBottomLight: Color,
    val accentColor: Color
) {
    companion object {
        val CLEAR_SUNNY = WeatherPhenomenon(
            0, "Clear & Sunny", "ಪ್ರಖರ ಬಿಸಿಲು", "☀️",
            Color(0xFF1A3A5C), Color(0xFF2B5876),
            Color(0xFF1E88E5), Color(0xFF64B5F6),
            Color(0xFFFFCA28)
        )
        val PARTLY_CLOUDY = WeatherPhenomenon(
            1, "Partly Cloudy", "ಭಾಗಶಃ ಮೋಡ", "⛅",
            Color(0xFF243B55), Color(0xFF3E5879),
            Color(0xFF42A5F5), Color(0xFF90CAF9),
            Color(0xFFFFD54F)
        )
        val OVERCAST_CLOUDY = WeatherPhenomenon(
            2, "Overcast Clouds", "ಮೋಡ ಕವಿದ ವಾತಾವರಣ", "☁️",
            Color(0xFF263238), Color(0xFF37474F),
            Color(0xFF607D8B), Color(0xFF90A4AE),
            Color(0xFFB0BEC5)
        )
        val FOG_MIST = WeatherPhenomenon(
            3, "Mist & Fog", "ದಟ್ಟ ಮಂಜು", "🌫️",
            Color(0xFF2C3E50), Color(0xFF4A607A),
            Color(0xFF78909C), Color(0xFFB0BEC5),
            Color(0xFFCFD8DC)
        )
        val DRIZZLE = WeatherPhenomenon(
            4, "Light Drizzle", "ತುಂತುರು ಮಳೆ", "🌦️",
            Color(0xFF1B3649), Color(0xFF2C5364),
            Color(0xFF29B6F6), Color(0xFF81D4FA),
            Color(0xFF4FC3F7)
        )
        val HEAVY_RAIN = WeatherPhenomenon(
            5, "Monsoon Rain", "ಭಾರೀ ಮಳೆ", "🌧️",
            Color(0xFF0F2027), Color(0xFF203A43),
            Color(0xFF1565C0), Color(0xFF42A5F5),
            Color(0xFF29B6F6)
        )
        val THUNDERSTORM = WeatherPhenomenon(
            6, "Thunderstorm", "ಗುಡುಗು ಸಹಿತ ಮಳೆ", "⛈️",
            Color(0xFF141124), Color(0xFF282142),
            Color(0xFF311B92), Color(0xFF5E35B1),
            Color(0xFFFFEE58)
        )
        val SNOW_HAIL = WeatherPhenomenon(
            7, "Hail & Frost", "ಆಲಿಕಲ್ಲು / ಹಿಮ", "❄️",
            Color(0xFF1D3557), Color(0xFF457B9D),
            Color(0xFF4DD0E1), Color(0xFFB2EBF2),
            Color(0xFFE0F7FA)
        )

        val entries = listOf(
            CLEAR_SUNNY, PARTLY_CLOUDY, OVERCAST_CLOUDY, FOG_MIST,
            DRIZZLE, HEAVY_RAIN, THUNDERSTORM, SNOW_HAIL
        )

        fun values(): List<WeatherPhenomenon> = entries

        fun fromWmoCode(code: Int): WeatherPhenomenon = when (code) {
            0 -> CLEAR_SUNNY
            1, 2 -> PARTLY_CLOUDY
            3 -> OVERCAST_CLOUDY
            45, 48 -> FOG_MIST
            51, 53, 55, 56, 57, 80 -> DRIZZLE
            61, 63, 65, 66, 67, 81, 82 -> HEAVY_RAIN
            71, 73, 75, 77, 85, 86 -> SNOW_HAIL
            95, 96, 99 -> THUNDERSTORM
            else -> PARTLY_CLOUDY
        }
    }
}

data class WeatherCityPreset(
    val nameEn: String,
    val nameKn: String,
    val lat: Double,
    val lon: Double
)

data class LiveWeatherState(
    val city: WeatherCityPreset,
    val tempC: Int,
    val feelsLikeC: Int,
    val humidity: Int,
    val windKmh: Int,
    val phenomenon: WeatherPhenomenon,
    val isLive: Boolean
)

data class WeatherLocationSearchResult(
    val name: String,
    val admin1: String,
    val country: String,
    val latitude: Double,
    val longitude: Double
) {
    fun displayLabel(): String {
        val parts = listOf(name, admin1, country).filter { it.isNotBlank() }.distinct()
        return parts.joinToString(", ")
    }
}

object LiveOemWeatherRepository {
    private const val PREFS_NAME = "oem_live_weather_prefs"

    fun hasLocationPermission(context: Context): Boolean {
        val fine = androidx.core.content.ContextCompat.checkSelfPermission(
            context, android.Manifest.permission.ACCESS_FINE_LOCATION
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED
        val coarse = androidx.core.content.ContextCompat.checkSelfPermission(
            context, android.Manifest.permission.ACCESS_COARSE_LOCATION
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED
        return fine || coarse
    }

    @android.annotation.SuppressLint("MissingPermission")
    private suspend fun resolveDeviceCoordinates(context: Context): Pair<Double, Double>? {
        if (!hasLocationPermission(context)) return null
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? android.location.LocationManager ?: return null
        val providers = listOf(
            android.location.LocationManager.GPS_PROVIDER,
            android.location.LocationManager.NETWORK_PROVIDER,
            android.location.LocationManager.PASSIVE_PROVIDER
        )
        var bestLoc: android.location.Location? = null
        for (p in providers) {
            val loc = runCatching { lm.getLastKnownLocation(p) }.getOrNull() ?: continue
            if (bestLoc == null || loc.time > bestLoc.time) {
                bestLoc = loc
            }
        }
        if (bestLoc != null && (System.currentTimeMillis() - bestLoc.time) < 5 * 60 * 1000L) {
            return bestLoc.latitude to bestLoc.longitude
        }

        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
            val enabledProviders = listOf(
                android.location.LocationManager.NETWORK_PROVIDER,
                android.location.LocationManager.GPS_PROVIDER
            ).filter { runCatching { lm.isProviderEnabled(it) }.getOrDefault(false) }

            for (provider in enabledProviders) {
                val fresh = kotlinx.coroutines.withTimeoutOrNull(4500L) {
                    kotlinx.coroutines.suspendCancellableCoroutine<android.location.Location?> { cont ->
                        val cancelSignal = android.os.CancellationSignal()
                        cont.invokeOnCancellation { cancelSignal.cancel() }
                        runCatching {
                            lm.getCurrentLocation(
                                provider,
                                cancelSignal,
                                context.mainExecutor
                            ) { location ->
                                if (cont.isActive) cont.resume(location, null)
                            }
                        }.onFailure {
                            if (cont.isActive) cont.resume(null, null)
                        }
                    }
                }
                if (fresh != null) {
                    return fresh.latitude to fresh.longitude
                }
            }
        }

        return bestLoc?.let { it.latitude to it.longitude }
    }

    private fun resolveIpCoordinates(): Triple<Double, Double, String>? {
        val endpoints = listOf("https://ipwho.is/", "https://ipapi.co/json/")
        for (ep in endpoints) {
            val res = runCatching {
                val conn = (java.net.URL(ep).openConnection() as java.net.HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 4500
                    readTimeout = 4500
                    setRequestProperty("User-Agent", "Md3CalendarApp/1.0")
                }
                if (conn.responseCode in 200..299) {
                    val json = org.json.JSONObject(conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() })
                    if (json.optBoolean("success", true) && json.has("latitude") && json.has("longitude")) {
                        val lat = json.getDouble("latitude")
                        val lon = json.getDouble("longitude")
                        val city = json.optString("city", "").ifBlank { json.optString("region", "Current Location") }
                        val region = json.optString("region_code", "").ifBlank { json.optString("country_code", "") }
                        val label = if (region.isNotBlank()) "$city, $region" else city
                        Triple(lat, lon, label)
                    } else null
                } else null
            }.getOrNull()
            if (res != null) return res
        }
        return null
    }

    private fun reverseGeocodeCity(context: Context, lat: Double, lon: Double): Pair<String, String> {
        return runCatching {
            @Suppress("DEPRECATION")
            val list = android.location.Geocoder(context, java.util.Locale.getDefault()).getFromLocation(lat, lon, 1)
            val addr = list?.firstOrNull()
            val locality = addr?.locality ?: addr?.subLocality ?: addr?.subAdminArea ?: addr?.adminArea
            val state = addr?.adminArea ?: addr?.countryCode ?: ""
            if (!locality.isNullOrBlank()) {
                val shortState = if (state.contains("Karnataka", ignoreCase = true)) "KA" else state.take(12)
                val full = if (shortState.isNotBlank()) "$locality, $shortState" else locality
                full to full
            } else {
                val fmt = String.format(java.util.Locale.US, "%.3f°N, %.3f°E", lat, lon)
                "Current ($fmt)" to "ಪ್ರಸ್ತುತ ಸ್ಥಳ ($fmt)"
            }
        }.getOrElse {
            val fmt = String.format(java.util.Locale.US, "%.3f°N, %.3f°E", lat, lon)
            "Current ($fmt)" to "ಪ್ರಸ್ತುತ ಸ್ಥಳ ($fmt)"
        }
    }

    suspend fun searchLocations(query: String): List<WeatherLocationSearchResult> {
        val trimmed = query.trim()
        if (trimmed.length < 2) return emptyList()
        return kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching {
                val encoded = java.net.URLEncoder.encode(trimmed, "UTF-8")
                val urlStr = "https://geocoding-api.open-meteo.com/v1/search?name=$encoded&count=8&language=en&format=json"
                val conn = (java.net.URL(urlStr).openConnection() as java.net.HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 6000
                    readTimeout = 6000
                }
                if (conn.responseCode in 200..299) {
                    val raw = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                    val root = org.json.JSONObject(raw)
                    val arr = root.optJSONArray("results") ?: return@runCatching emptyList()
                    val out = mutableListOf<WeatherLocationSearchResult>()
                    for (i in 0 until arr.length()) {
                        val item = arr.getJSONObject(i)
                        out.add(
                            WeatherLocationSearchResult(
                                name = item.optString("name", ""),
                                admin1 = item.optString("admin1", ""),
                                country = item.optString("country", ""),
                                latitude = item.getDouble("latitude"),
                                longitude = item.getDouble("longitude")
                            )
                        )
                    }
                    out
                } else emptyList()
            }.getOrDefault(emptyList())
        }
    }

    fun getCached(
        context: Context,
        useCustom: Boolean,
        customNameEn: String,
        customNameKn: String,
        customLat: Double,
        customLon: Double
    ): LiveWeatherState {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val key = if (useCustom && customNameEn.isNotBlank()) "custom_$customNameEn" else "live_gps"
        val defaultEn = if (useCustom && customNameEn.isNotBlank()) customNameEn else "Detecting Current Location..."
        val defaultKn = if (useCustom && customNameKn.isNotBlank()) customNameKn else "ಪ್ರಸ್ತುತ ಸ್ಥಳ ಪಡೆಯಲಾಗುತ್ತಿದೆ..."
        val savedNameEn = prefs.getString("nameEn_$key", defaultEn) ?: defaultEn
        val savedNameKn = prefs.getString("nameKn_$key", defaultKn) ?: defaultKn
        val savedLat = java.lang.Double.longBitsToDouble(
            prefs.getLong("lat_$key", java.lang.Double.doubleToRawLongBits(if (useCustom) customLat else 0.0))
        )
        val savedLon = java.lang.Double.longBitsToDouble(
            prefs.getLong("lon_$key", java.lang.Double.doubleToRawLongBits(if (useCustom) customLon else 0.0))
        )
        val temp = prefs.getInt("temp_$key", 24)
        val feels = prefs.getInt("feels_$key", 24)
        val hum = prefs.getInt("hum_$key", 56)
        val wind = prefs.getInt("wind_$key", 11)
        val phenIdx = prefs.getInt("phen_$key", WeatherPhenomenon.PARTLY_CLOUDY.ordinal)
        val phenomenon = WeatherPhenomenon.entries.getOrElse(phenIdx) { WeatherPhenomenon.PARTLY_CLOUDY }
        return LiveWeatherState(
            city = WeatherCityPreset(savedNameEn, savedNameKn, savedLat, savedLon),
            tempC = temp,
            feelsLikeC = feels,
            humidity = hum,
            windKmh = wind,
            phenomenon = phenomenon,
            isLive = false
        )
    }

    suspend fun fetchLive(
        context: Context,
        useCustom: Boolean,
        customNameEn: String,
        customNameKn: String,
        customLat: Double,
        customLon: Double
    ): LiveWeatherState {
        return kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val cacheKey: String
            val resolvedPreset: WeatherCityPreset?

            if (useCustom && customNameEn.isNotBlank() && (customLat != 0.0 || customLon != 0.0)) {
                cacheKey = "custom_$customNameEn"
                resolvedPreset = WeatherCityPreset(customNameEn, customNameKn.ifBlank { customNameEn }, customLat, customLon)
            } else {
                cacheKey = "live_gps"
                val coords = resolveDeviceCoordinates(context)
                if (coords != null) {
                    val (lat, lon) = coords
                    val (labelEn, labelKn) = reverseGeocodeCity(context, lat, lon)
                    resolvedPreset = WeatherCityPreset(labelEn, labelKn, lat, lon)
                } else {
                    val ipLoc = resolveIpCoordinates()
                    if (ipLoc != null) {
                        resolvedPreset = WeatherCityPreset(ipLoc.third, ipLoc.third, ipLoc.first, ipLoc.second)
                    } else {
                        val cached = getCached(context, false, "", "", 0.0, 0.0)
                        resolvedPreset = if (cached.city.lat != 0.0 || cached.city.lon != 0.0) cached.city else null
                    }
                }
            }

            if (resolvedPreset == null) {
                return@withContext LiveWeatherState(
                    city = WeatherCityPreset("Enable GPS for Live Weather", "ನೇರ ಹವಾಮಾನಕ್ಕಾಗಿ GPS ಆನ್ ಮಾಡಿ", 0.0, 0.0),
                    tempC = 24,
                    feelsLikeC = 24,
                    humidity = 55,
                    windKmh = 10,
                    phenomenon = WeatherPhenomenon.PARTLY_CLOUDY,
                    isLive = false
                )
            }

            val urlStr = "https://api.open-meteo.com/v1/forecast?latitude=${resolvedPreset.lat}&longitude=${resolvedPreset.lon}&current=temperature_2m,relative_humidity_2m,apparent_temperature,is_day,weather_code,wind_speed_10m&timezone=auto"

            val fetched = runCatching {
                val conn = (java.net.URL(urlStr).openConnection() as java.net.HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 7000
                    readTimeout = 7000
                }
                if (conn.responseCode in 200..299) {
                    val raw = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                    val root = org.json.JSONObject(raw)
                    val cur = root.getJSONObject("current")
                    val temp = kotlin.math.round(cur.getDouble("temperature_2m")).toInt()
                    val feels = kotlin.math.round(cur.getDouble("apparent_temperature")).toInt()
                    val hum = cur.getInt("relative_humidity_2m")
                    val wind = kotlin.math.round(cur.getDouble("wind_speed_10m")).toInt()
                    val wmo = cur.getInt("weather_code")
                    val phenomenon = WeatherPhenomenon.fromWmoCode(wmo)

                    prefs.edit()
                        .putString("nameEn_$cacheKey", resolvedPreset.nameEn)
                        .putString("nameKn_$cacheKey", resolvedPreset.nameKn)
                        .putLong("lat_$cacheKey", java.lang.Double.doubleToRawLongBits(resolvedPreset.lat))
                        .putLong("lon_$cacheKey", java.lang.Double.doubleToRawLongBits(resolvedPreset.lon))
                        .putInt("temp_$cacheKey", temp)
                        .putInt("feels_$cacheKey", feels)
                        .putInt("hum_$cacheKey", hum)
                        .putInt("wind_$cacheKey", wind)
                        .putInt("phen_$cacheKey", phenomenon.ordinal)
                        .apply()

                    LiveWeatherState(resolvedPreset, temp, feels, hum, wind, phenomenon, isLive = true)
                } else null
            }.getOrNull()

            fetched ?: getCached(context, useCustom, customNameEn, customNameKn, customLat, customLon)
        }
    }
}

@Composable
fun WeatherLocationSearchDialog(
    kannadaMode: Boolean,
    usingCustomLocation: Boolean,
    onDismiss: () -> Unit,
    onUseCurrentLocation: () -> Unit,
    onSelectLocation: (WeatherLocationSearchResult) -> Unit
) {
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<WeatherLocationSearchResult>>(emptyList()) }
    var isSearching by remember { mutableStateOf(false) }

    LaunchedEffect(query) {
        val trimmed = query.trim()
        if (trimmed.length < 2) {
            results = emptyList()
            isSearching = false
            return@LaunchedEffect
        }
        isSearching = true
        kotlinx.coroutines.delay(320L)
        results = LiveOemWeatherRepository.searchLocations(trimmed)
        isSearching = false
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Search,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = if (kannadaMode) "ಸ್ಥಳ ಹುಡುಕಿ (Weather Location)" else "Search Weather Location",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = {
                        Text(
                            if (kannadaMode) "ನಗರ ಅಥವಾ ಪಟ್ಟಣದ ಹೆಸರು ಟೈಪ್ ಮಾಡಿ..."
                            else "Type city, town, or postal code..."
                        )
                    },
                    leadingIcon = {
                        Icon(Icons.Default.LocationOn, contentDescription = null)
                    },
                    trailingIcon = {
                        if (query.isNotEmpty()) {
                            IconButton(onClick = { query = "" }) {
                                Icon(Icons.Default.Close, contentDescription = "Clear")
                            }
                        }
                    },
                    shape = RoundedCornerShape(14.dp)
                )

                Surface(
                    onClick = {
                        onUseCurrentLocation()
                        onDismiss()
                    },
                    shape = RoundedCornerShape(12.dp),
                    color = if (!usingCustomLocation) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHigh
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.MyLocation,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (kannadaMode) "ಪ್ರಸ್ತುತ GPS ಸ್ಥಳ ಬಳಸಿ (Auto)" else "Use My Current GPS Location",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = if (kannadaMode) "ನೇರ ಸ್ಥಳದ ಹವಾಮಾನವನ್ನು ಸ್ವಯಂಚಾಲಿತವಾಗಿ ತೋರಿಸುತ್ತದೆ" else "Automatically detects live weather where you are",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                if (isSearching) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (kannadaMode) "ಸ್ಥಳಗಳನ್ನು ಹುಡುಕಲಾಗುತ್ತಿದೆ..." else "Searching locations...",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                } else if (results.isNotEmpty()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 220.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        results.forEach { item ->
                            Surface(
                                onClick = {
                                    onSelectLocation(item)
                                    onDismiss()
                                },
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.LocationOn,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.secondary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = item.displayLabel(),
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = String.format(java.util.Locale.US, "%.2f°, %.2f°", item.latitude, item.longitude),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                } else if (query.trim().length >= 2) {
                    Text(
                        text = if (kannadaMode) "ಯಾವುದೇ ಸ್ಥಳ ಕಂಡುಬಂದಿಲ್ಲ" else "No matching locations found",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(if (kannadaMode) "ಮುಚ್ಚಿ" else "Close")
            }
        }
    )
}

@Composable
fun LiveOemWeatherCard(
    kannadaMode: Boolean,
    useCustomLocation: Boolean = false,
    customNameEn: String = "",
    customNameKn: String = "",
    customLat: Double = 0.0,
    customLon: Double = 0.0,
    useFahrenheit: Boolean = false,
    onSelectCustomLocation: (WeatherLocationSearchResult) -> Unit = {},
    onResetToCurrentLocation: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val darkTheme = isSystemInDarkTheme()

    var refreshNonce by remember { mutableStateOf(0) }
    var showLocationSearch by remember { mutableStateOf(false) }
    var weather by remember(useCustomLocation, customNameEn, customLat, customLon) {
        mutableStateOf(
            LiveOemWeatherRepository.getCached(
                context, useCustomLocation, customNameEn, customNameKn, customLat, customLon
            )
        )
    }
    var previewPhenomenon by remember { mutableStateOf<WeatherPhenomenon?>(null) }

    val locationPermissionLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        contract = androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        if (grants.values.any { it }) {
            refreshNonce++
        }
    }

    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, useCustomLocation) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME && !useCustomLocation) {
                refreshNonce++
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(useCustomLocation, customNameEn, customLat, customLon, refreshNonce) {
        if (!useCustomLocation && !LiveOemWeatherRepository.hasLocationPermission(context)) {
            locationPermissionLauncher.launch(
                arrayOf(
                    android.Manifest.permission.ACCESS_FINE_LOCATION,
                    android.Manifest.permission.ACCESS_COARSE_LOCATION
                )
            )
        }
        previewPhenomenon = null
        weather = LiveOemWeatherRepository.fetchLive(
            context, useCustomLocation, customNameEn, customNameKn, customLat, customLon
        )
    }

    if (showLocationSearch) {
        WeatherLocationSearchDialog(
            kannadaMode = kannadaMode,
            usingCustomLocation = useCustomLocation,
            onDismiss = { showLocationSearch = false },
            onUseCurrentLocation = {
                onResetToCurrentLocation()
                refreshNonce++
            },
            onSelectLocation = { selected ->
                onSelectCustomLocation(selected)
                refreshNonce++
            }
        )
    }

    val activePhenomenon = previewPhenomenon ?: weather.phenomenon
    val isWeatherSpeaking = HolidayTtsManager.isSpeakingState && HolidayTtsManager.activeSourceState == "oem_weather"
    val isWeatherPaused = HolidayTtsManager.isPausedState && HolidayTtsManager.activeSourceState == "oem_weather"

    val infiniteTransition = rememberInfiniteTransition(label = "OemWeatherRealPhysics")
    val fastPhase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1800, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "FastWeatherClock"
    )
    val slowDrift by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 14000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "SlowCloudClock"
    )
    val pulse by infiniteTransition.animateFloat(
        initialValue = 0.90f,
        targetValue = 1.15f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1900, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "SolarCoronaPulse"
    )

    val topSky by animateColorAsState(
        targetValue = if (darkTheme) activePhenomenon.skyTopDark else activePhenomenon.skyTopLight,
        animationSpec = tween(500),
        label = "SkyTop"
    )
    val bottomSky by animateColorAsState(
        targetValue = if (darkTheme) activePhenomenon.skyBottomDark else activePhenomenon.skyBottomLight,
        animationSpec = tween(500),
        label = "SkyBottom"
    )

    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = Color.Transparent),
        modifier = modifier
            .fillMaxWidth()
            .border(
                width = 1.dp,
                color = activePhenomenon.accentColor.copy(alpha = 0.42f),
                shape = RoundedCornerShape(20.dp)
            )
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(Brush.verticalGradient(listOf(topSky, bottomSky)))
        ) {
            androidx.compose.foundation.Canvas(
                modifier = Modifier.matchParentSize()
            ) {
                val w = size.width
                val h = size.height

                if (activePhenomenon == WeatherPhenomenon.THUNDERSTORM) {
                    val flashCycle = (fastPhase * 2f) % 1f
                    if (flashCycle < 0.09f) {
                        val flashAlpha = 0.28f * (1f - flashCycle / 0.09f)
                        drawRect(
                            brush = Brush.radialGradient(
                                colors = listOf(Color(0xFFFFF9C4).copy(alpha = flashAlpha), Color.Transparent),
                                center = androidx.compose.ui.geometry.Offset(w * 0.72f, h * 0.20f),
                                radius = w * 0.85f
                            ),
                            size = size
                        )
                    }
                }

                if (activePhenomenon == WeatherPhenomenon.CLEAR_SUNNY ||
                    activePhenomenon == WeatherPhenomenon.PARTLY_CLOUDY
                ) {
                    val sunCenter = androidx.compose.ui.geometry.Offset(w * 0.83f, h * 0.27f)
                    val coreR = if (activePhenomenon == WeatherPhenomenon.CLEAR_SUNNY) 24.dp.toPx() else 19.dp.toPx()

                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                Color(0xFFFFE082).copy(alpha = 0.36f),
                                Color(0xFFFFB300).copy(alpha = 0.12f),
                                Color.Transparent
                            ),
                            center = sunCenter,
                            radius = coreR * 2.8f * pulse
                        ),
                        radius = coreR * 2.8f * pulse,
                        center = sunCenter
                    )

                    val beamCount = 16
                    for (b in 0 until beamCount) {
                        val angle = Math.toRadians((b * (360.0 / beamCount)) + (slowDrift * 360.0))
                        val inner = coreR * 1.15f
                        val outer = coreR * (1.75f + 0.25f * kotlin.math.sin(fastPhase * Math.PI * 2 + b).toFloat())
                        drawLine(
                            color = Color(0xFFFFF59D).copy(alpha = if (b % 2 == 0) 0.52f else 0.26f),
                            start = androidx.compose.ui.geometry.Offset(
                                sunCenter.x + (kotlin.math.cos(angle) * inner).toFloat(),
                                sunCenter.y + (kotlin.math.sin(angle) * inner).toFloat()
                            ),
                            end = androidx.compose.ui.geometry.Offset(
                                sunCenter.x + (kotlin.math.cos(angle) * outer).toFloat(),
                                sunCenter.y + (kotlin.math.sin(angle) * outer).toFloat()
                            ),
                            strokeWidth = if (b % 2 == 0) 2.2.dp.toPx() else 1.2.dp.toPx(),
                            cap = androidx.compose.ui.graphics.StrokeCap.Round
                        )
                    }

                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(Color.White, Color(0xFFFFD54F)),
                            center = sunCenter,
                            radius = coreR
                        ),
                        radius = coreR,
                        center = sunCenter
                    )

                    if (activePhenomenon == WeatherPhenomenon.CLEAR_SUNNY) {
                        drawCircle(
                            color = Color(0xFFFFF9C4).copy(alpha = 0.14f),
                            radius = 9.dp.toPx(),
                            center = androidx.compose.ui.geometry.Offset(w * 0.64f, h * 0.52f)
                        )
                        drawCircle(
                            color = Color(0xFFFFE082).copy(alpha = 0.10f),
                            radius = 14.dp.toPx(),
                            center = androidx.compose.ui.geometry.Offset(w * 0.50f, h * 0.70f)
                        )
                    }
                }

                if (activePhenomenon == WeatherPhenomenon.PARTLY_CLOUDY ||
                    activePhenomenon == WeatherPhenomenon.OVERCAST_CLOUDY ||
                    activePhenomenon == WeatherPhenomenon.DRIZZLE ||
                    activePhenomenon == WeatherPhenomenon.HEAVY_RAIN ||
                    activePhenomenon == WeatherPhenomenon.THUNDERSTORM
                ) {
                    val isStorm = activePhenomenon == WeatherPhenomenon.THUNDERSTORM || activePhenomenon == WeatherPhenomenon.HEAVY_RAIN
                    val topCloudTint = if (isStorm) Color(0xFF78909C).copy(alpha = 0.36f) else Color.White.copy(alpha = 0.30f)
                    val shadowCloudTint = if (isStorm) Color(0xFF263238).copy(alpha = 0.42f) else Color(0xFFCFD8DC).copy(alpha = 0.22f)

                    val layers = listOf(
                        Triple(((slowDrift * (w + 220f)) % (w + 220f)) - 110f, h * 0.20f, 1.05f),
                        Triple((((slowDrift + 0.48f) * (w + 240f)) % (w + 240f)) - 120f, h * 0.33f, 0.85f),
                        Triple((((slowDrift + 0.76f) * (w + 200f)) % (w + 200f)) - 100f, h * 0.15f, 0.72f)
                    )
                    layers.forEach { (cx, cy, sc) ->
                        drawCircle(shadowCloudTint, radius = 24.dp.toPx() * sc, center = androidx.compose.ui.geometry.Offset(cx + 18.dp.toPx() * sc, cy + 7.dp.toPx() * sc))
                        drawCircle(topCloudTint, radius = 21.dp.toPx() * sc, center = androidx.compose.ui.geometry.Offset(cx, cy))
                        drawCircle(topCloudTint, radius = 28.dp.toPx() * sc, center = androidx.compose.ui.geometry.Offset(cx + 22.dp.toPx() * sc, cy - 6.dp.toPx() * sc))
                        drawCircle(topCloudTint, radius = 20.dp.toPx() * sc, center = androidx.compose.ui.geometry.Offset(cx + 44.dp.toPx() * sc, cy + 1.dp.toPx() * sc))
                    }
                }

                if (activePhenomenon == WeatherPhenomenon.FOG_MIST) {
                    for (band in 0..4) {
                        val bandY = h * (0.16f + band * 0.18f)
                        val swayX = kotlin.math.sin((slowDrift * Math.PI * 4) + band * 1.3).toFloat() * 36.dp.toPx()
                        drawRoundRect(
                            brush = Brush.horizontalGradient(
                                listOf(
                                    Color.Transparent,
                                    Color.White.copy(alpha = 0.18f + (band % 2) * 0.06f),
                                    Color.Transparent
                                )
                            ),
                            topLeft = androidx.compose.ui.geometry.Offset(swayX - 30f, bandY),
                            size = androidx.compose.ui.geometry.Size(w + 60f, 16.dp.toPx()),
                            cornerRadius = androidx.compose.ui.geometry.CornerRadius(16.dp.toPx(), 16.dp.toPx())
                        )
                    }
                }

                if (activePhenomenon == WeatherPhenomenon.DRIZZLE ||
                    activePhenomenon == WeatherPhenomenon.HEAVY_RAIN ||
                    activePhenomenon == WeatherPhenomenon.THUNDERSTORM
                ) {
                    val isDrizzle = activePhenomenon == WeatherPhenomenon.DRIZZLE
                    val dropCount = if (isDrizzle) 22 else 44
                    val streakLen = if (isDrizzle) 11.dp.toPx() else 21.dp.toPx()
                    val windSlant = if (isDrizzle) 3.5.dp.toPx() else 8.5.dp.toPx()
                    val speedMul = if (isDrizzle) 1.5f else 3.0f

                    for (d in 0 until dropCount) {
                        val seedX = ((d * 73 + 19) % 100) / 100f
                        val seedY = ((d * 41 + 7) % 100) / 100f
                        val prog = (seedY + fastPhase * speedMul) % 1f
                        val dx = seedX * w
                        val dy = prog * h
                        val isForeground = d % 3 == 0

                        drawLine(
                            color = Color(0xFFE1F5FE).copy(alpha = if (isDrizzle) 0.48f else if (isForeground) 0.78f else 0.42f),
                            start = androidx.compose.ui.geometry.Offset(dx, dy),
                            end = androidx.compose.ui.geometry.Offset(dx - windSlant, dy + streakLen),
                            strokeWidth = if (isDrizzle) 1.1.dp.toPx() else if (isForeground) 2.0.dp.toPx() else 1.2.dp.toPx(),
                            cap = androidx.compose.ui.graphics.StrokeCap.Round
                        )

                        if (prog > 0.88f && d % 4 == 0) {
                            val splashT = (prog - 0.88f) / 0.12f
                            drawOval(
                                color = Color.White.copy(alpha = 0.45f * (1f - splashT)),
                                topLeft = androidx.compose.ui.geometry.Offset(dx - windSlant - (8.dp.toPx() * splashT), h - 6.dp.toPx()),
                                size = androidx.compose.ui.geometry.Size(16.dp.toPx() * splashT + 3.dp.toPx(), 4.dp.toPx()),
                                style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.dp.toPx())
                            )
                        }
                    }
                }

                if (activePhenomenon == WeatherPhenomenon.THUNDERSTORM) {
                    val boltCycle = (fastPhase * 2f) % 1f
                    if (boltCycle in 0.01f..0.12f) {
                        val bx = w * 0.74f
                        val mainBolt = androidx.compose.ui.graphics.Path().apply {
                            moveTo(bx, h * 0.12f)
                            lineTo(bx - 16.dp.toPx(), h * 0.40f)
                            lineTo(bx + 3.dp.toPx(), h * 0.42f)
                            lineTo(bx - 15.dp.toPx(), h * 0.76f)
                            lineTo(bx - 4.dp.toPx(), h * 0.92f)
                        }
                        val branchBolt = androidx.compose.ui.graphics.Path().apply {
                            moveTo(bx - 8.dp.toPx(), h * 0.41f)
                            lineTo(bx + 14.dp.toPx(), h * 0.62f)
                            lineTo(bx + 8.dp.toPx(), h * 0.74f)
                        }
                        drawPath(
                            path = mainBolt,
                            color = Color(0xFFFFF59D).copy(alpha = 0.45f),
                            style = androidx.compose.ui.graphics.drawscope.Stroke(width = 6.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round)
                        )
                        drawPath(
                            path = mainBolt,
                            color = Color.White,
                            style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2.4.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round)
                        )
                        drawPath(
                            path = branchBolt,
                            color = Color(0xFFFFF176),
                            style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.6.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round)
                        )
                    }
                }

                if (activePhenomenon == WeatherPhenomenon.SNOW_HAIL) {
                    for (s in 0 until 28) {
                        val sxBase = ((s * 67 + 13) % 100) / 100f * w
                        val syProg = (((s * 31 + 11) % 100) / 100f + fastPhase * 0.75f) % 1f
                        val sway = kotlin.math.sin((fastPhase * Math.PI * 2) + s * 0.9).toFloat() * 12.dp.toPx()
                        val cx = sxBase + sway
                        val cy = syProg * h

                        if (s % 2 == 0) {
                            val armR = if (s % 4 == 0) 5.dp.toPx() else 3.5.dp.toPx()
                            for (arm in 0 until 3) {
                                val aRad = Math.toRadians(arm * 60.0 + (fastPhase * 90.0))
                                val dx = (kotlin.math.cos(aRad) * armR).toFloat()
                                val dy = (kotlin.math.sin(aRad) * armR).toFloat()
                                drawLine(
                                    color = Color.White.copy(alpha = 0.85f),
                                    start = androidx.compose.ui.geometry.Offset(cx - dx, cy - dy),
                                    end = androidx.compose.ui.geometry.Offset(cx + dx, cy + dy),
                                    strokeWidth = 1.2.dp.toPx(),
                                    cap = androidx.compose.ui.graphics.StrokeCap.Round
                                )
                            }
                        } else {
                            drawCircle(
                                color = Color(0xFFE0F7FA).copy(alpha = 0.75f),
                                radius = 2.4.dp.toPx(),
                                center = androidx.compose.ui.geometry.Offset(cx, cy)
                            )
                        }
                    }
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // TOP ROW: Location Pill (full available width) + Action Buttons
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.weight(1f).padding(end = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Surface(
                            onClick = { showLocationSearch = true },
                            shape = CircleShape,
                            color = Color.White.copy(alpha = 0.20f),
                            modifier = Modifier.weight(1f, fill = false)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                            ) {
                                Icon(
                                    imageVector = if (!useCustomLocation) Icons.Default.MyLocation else Icons.Default.Search,
                                    contentDescription = "Search or change location",
                                    tint = if (!useCustomLocation) Color(0xFF80CBC4) else Color.White,
                                    modifier = Modifier.size(13.dp)
                                )
                                Text(
                                    text = if (kannadaMode) weather.city.nameKn else weather.city.nameEn,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        if (weather.isLive && previewPhenomenon == null) {
                            Surface(
                                shape = CircleShape,
                                color = Color(0xFF4CAF50).copy(alpha = 0.36f)
                            ) {
                                Text(
                                    text = if (!useCustomLocation) "LIVE" else "ON",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFFC8E6C9),
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        AnimatedVisibility(
                            visible = isWeatherSpeaking || isWeatherPaused,
                            enter = fadeIn(tween(160)) + scaleIn(tween(160), initialScale = 0.75f),
                            exit = fadeOut(tween(140)) + scaleOut(tween(140), targetScale = 0.75f)
                        ) {
                            Surface(
                                onClick = {
                                    if (isWeatherSpeaking) HolidayTtsManager.pause()
                                    else HolidayTtsManager.resume(context)
                                },
                                shape = CircleShape,
                                color = Color.White,
                                modifier = Modifier.size(28.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = if (isWeatherSpeaking) Icons.Default.Pause else Icons.Default.PlayArrow,
                                        contentDescription = "Pause or resume weather",
                                        tint = topSky,
                                        modifier = Modifier.size(15.dp)
                                    )
                                }
                            }
                        }

                        Surface(
                            onClick = {
                                val weatherSpeech = HolidayInfo(
                                    title = if (kannadaMode) "${weather.city.nameKn} ಹವಾಮಾನ" else "${weather.city.nameEn} Weather",
                                    type = if (kannadaMode) activePhenomenon.titleKn else activePhenomenon.titleEn,
                                    importance = if (kannadaMode) {
                                        "ತಾಪಮಾನ ${weather.tempC} ಡಿಗ್ರಿ ಸೆಲ್ಸಿಯಸ್, ಅನುಭವ ${weather.feelsLikeC} ಡಿಗ್ರಿ, ತೇವಾಂಶ ${weather.humidity} ಪ್ರತಿಶತ, ಗಾಳಿಯ ವೇಗ ಗಂಟೆಗೆ ${weather.windKmh} ಕಿಲೋಮೀಟರ್."
                                    } else {
                                        "Temperature ${weather.tempC} degrees Celsius, feels like ${weather.feelsLikeC} degrees, humidity ${weather.humidity} percent, wind ${weather.windKmh} kilometers per hour."
                                    },
                                    tradition = "",
                                    symbol = HolidaySymbol.NEW_YEAR_SPARK
                                )
                                HolidayTtsManager.speakNextRandomVoice(
                                    context = context,
                                    holiday = weatherSpeech,
                                    includeDescription = true,
                                    kannadaMode = kannadaMode,
                                    sourceId = "oem_weather"
                                )
                            },
                            shape = CircleShape,
                            color = Color.White.copy(alpha = 0.20f),
                            modifier = Modifier.size(28.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Default.VolumeUp,
                                    contentDescription = "Read weather aloud",
                                    tint = Color.White,
                                    modifier = Modifier.size(15.dp)
                                )
                            }
                        }

                        Surface(
                            onClick = {
                                val all = WeatherPhenomenon.entries
                                val nextIdx = (activePhenomenon.ordinal + 1) % all.size
                                previewPhenomenon = all[nextIdx]
                            },
                            shape = CircleShape,
                            color = Color.White.copy(alpha = 0.20f),
                            modifier = Modifier.height(28.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                                modifier = Modifier.padding(horizontal = 7.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.AutoAwesome,
                                    contentDescription = "Preview all weather phenomena",
                                    tint = activePhenomenon.accentColor,
                                    modifier = Modifier.size(13.dp)
                                )
                                Text(
                                    text = "${activePhenomenon.ordinal + 1}/8",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }

                        Surface(
                            onClick = {
                                previewPhenomenon = null
                                refreshNonce++
                            },
                            shape = CircleShape,
                            color = Color.White.copy(alpha = 0.20f),
                            modifier = Modifier.size(28.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Default.Refresh,
                                    contentDescription = "Refresh live weather",
                                    tint = Color.White,
                                    modifier = Modifier.size(15.dp)
                                )
                            }
                        }
                    }
                }

                // MIDDLE ROW: Big Temperature + Full Unclipped Condition Title
                val displayTemp = if (useFahrenheit) kotlin.math.round(weather.tempC * 9.0 / 5.0 + 32).toInt() else weather.tempC
                val displayFeels = if (useFahrenheit) kotlin.math.round(weather.feelsLikeC * 9.0 / 5.0 + 32).toInt() else weather.feelsLikeC

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "${if (kannadaMode) KannadaCalendarHelper.toKannadaDigits(displayTemp) else displayTemp}°${if (useFahrenheit) "F" else "C"}",
                        style = MaterialTheme.typography.headlineLarge,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        maxLines = 1,
                        softWrap = false
                    )
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = activePhenomenon.emoji,
                            style = MaterialTheme.typography.titleLarge
                        )
                        Text(
                            text = if (kannadaMode) activePhenomenon.titleKn else activePhenomenon.titleEn,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                // BOTTOM ROW: 3 Full-Width Frosted Metric Pills (Feels Like, Humidity, Wind) — zero clipping
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val unitStr = if (useFahrenheit) "°F" else "°C"
                    val metrics = listOf(
                        Triple(
                            if (kannadaMode) "ಅನುಭವ" else "Feels",
                            "${if (kannadaMode) KannadaCalendarHelper.toKannadaDigits(displayFeels) else displayFeels}$unitStr",
                            "🌡️"
                        ),
                        Triple(
                            if (kannadaMode) "ತೇವಾಂಶ" else "Humidity",
                            "${if (kannadaMode) KannadaCalendarHelper.toKannadaDigits(weather.humidity) else weather.humidity}%",
                            "💧"
                        ),
                        Triple(
                            if (kannadaMode) "ಗಾಳಿ" else "Wind",
                            "${if (kannadaMode) KannadaCalendarHelper.toKannadaDigits(weather.windKmh) else weather.windKmh} km/h",
                            "🍃"
                        )
                    )
                    metrics.forEach { (label, value, iconEmoji) ->
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = Color.Black.copy(alpha = 0.22f),
                            modifier = Modifier.weight(1f)
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 5.dp)
                            ) {
                                Text(
                                    text = "$iconEmoji $label",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White.copy(alpha = 0.82f),
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Clip
                                )
                                Text(
                                    text = value,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Clip
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

data class PrajavaniQuoteData(
    val quoteText: String,
    val author: String,
    val sourceLabel: String,
    val isLiveFetched: Boolean
)

object PrajavaniQuoteRepository {
    private const val PREFS_NAME = "prajavani_daily_quotes_cache"

    private val curatedKannadaQuotes = listOf(
        PrajavaniQuoteData(
            quoteText = "ಬದುಕು ಜಟಕಾಬಂಡಿ, ವಿಧಿ ಅದರ ಸಾಹೇಬ; ಕುದುರೆ ನೀನ್, ಅವನು ಪೇಳ್ದಂತೆ ಪಯಣಿಗರು.",
            author = "ಡಿ. ವಿ. ಗುಂಡಪ್ಪ (ಮಂಕುತಿಮ್ಮನ ಕಗ್ಗ)",
            sourceLabel = "ಪ್ರಜಾವಾಣಿ ನುಡಿಮುತ್ತು",
            isLiveFetched = false
        ),
        PrajavaniQuoteData(
            quoteText = "ಓ ನನ್ನ ಚೇತನ, ಆಗು ನೀ ಅನಿಕೇತನ; ಎಲ್ಲಿಯೂ ನಿಲ್ಲದಿರು, ಮನೆಯನೆಂದೂ ಕಟ್ಟದಿರು.",
            author = "ರಾಷ್ಟ್ರಕವಿ ಕುವೆಂಪು",
            sourceLabel = "ಪ್ರಜಾವಾಣಿ ನುಡಿಮುತ್ತು",
            isLiveFetched = false
        ),
        PrajavaniQuoteData(
            quoteText = "ಕಾಯಕವೇ ಕೈಲಾಸ; ಸತ್ಯವ ನುಡಿಯುವುದೇ ದೇವಲೋಕ.",
            author = "ವಿಶ್ವಗುರು ಬಸವಣ್ಣ",
            sourceLabel = "ಪ್ರಜಾವಾಣಿ ನುಡಿಮುತ್ತು",
            isLiveFetched = false
        ),
        PrajavaniQuoteData(
            quoteText = "ನಾನು ಬಡವಿ ಆತ ಬಡವ ಒಲವೆ ನಮ್ಮ ಬದುಕು; ಬಳಸಿಕೊಂಡೆವದನೆ ನಾವು ಅದಕು ಇದಕು ಎದಕು.",
            author = "ದ. ರಾ. ಬೇಂದ್ರೆ",
            sourceLabel = "ಪ್ರಜಾವಾಣಿ ನುಡಿಮುತ್ತು",
            isLiveFetched = false
        ),
        PrajavaniQuoteData(
            quoteText = "ಸೋಲು ಗೆಲುವಿನ ಮೊದಲ ಮೆಟ್ಟಿಲು; ಪ್ರಯತ್ನ ನಿರಂತರವಾಗಿದ್ದರೆ ಯಶಸ್ಸು ಖಚಿತ.",
            author = "ಡಾ. ಶಿವರಾಮ ಕಾರಂತ",
            sourceLabel = "ಪ್ರಜಾವಾಣಿ ನುಡಿಮುತ್ತು",
            isLiveFetched = false
        ),
        PrajavaniQuoteData(
            quoteText = "ಪ್ರಕೃತಿಯನ್ನು ಪ್ರೀತಿಸುವವನು ಎಂದಿಗೂ ಒಂಟಿಯಾಗುವುದಿಲ್ಲ.",
            author = "ಕೆ. ಪಿ. ಪೂರ್ಣಚಂದ್ರ ತೇಜಸ್ವಿ",
            sourceLabel = "ಪ್ರಜಾವಾಣಿ ನುಡಿಮುತ್ತು",
            isLiveFetched = false
        ),
        PrajavaniQuoteData(
            quoteText = "ಕಾಲ ಯಾರಿಗೂ ಕಾಯುವುದಿಲ್ಲ; ಇಂದಿನ ಶ್ರಮವೇ ನಾಳೆಯ ಭವಿಷ್ಯವನ್ನು ನಿರ್ಮಿಸುತ್ತದೆ.",
            author = "ಪ್ರಜಾವಾಣಿ ಸಂಪಾದಕೀಯ ಸಂಗ್ರಹ",
            sourceLabel = "ಪ್ರಜಾವಾಣಿ ನುಡಿಮುತ್ತು",
            isLiveFetched = false
        )
    )

    fun getFallbackForDate(date: LocalDate): PrajavaniQuoteData {
        val idx = (date.dayOfYear.coerceAtLeast(1) - 1) % curatedKannadaQuotes.size
        return curatedKannadaQuotes[idx]
    }

    suspend fun fetchLiveQuote(context: Context, date: LocalDate, forceRefresh: Boolean = false): PrajavaniQuoteData {
        return kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val dateKey = date.toString()

            if (!forceRefresh) {
                val cachedQuote = prefs.getString("quote_$dateKey", null)
                val cachedAuthor = prefs.getString("author_$dateKey", null)
                if (!cachedQuote.isNullOrBlank()) {
                    return@withContext PrajavaniQuoteData(
                        quoteText = cachedQuote,
                        author = cachedAuthor ?: "ಪ್ರಜಾವಾಣಿ (Prajavani)",
                        sourceLabel = "ಪ್ರಜಾವಾಣಿ Live • ನುಡಿಮುತ್ತು",
                        isLiveFetched = true
                    )
                }
            }

            val endpoints = listOf(
                "https://www.prajavani.net/",
                "https://www.prajavani.net/entertainment",
                "https://www.prajavani.net/editorial"
            )

            for (urlStr in endpoints) {
                val parsed = runCatching {
                    val conn = (java.net.URL(urlStr).openConnection() as java.net.HttpURLConnection).apply {
                        requestMethod = "GET"
                        connectTimeout = 7000
                        readTimeout = 7000
                        instanceFollowRedirects = true
                        setRequestProperty(
                            "User-Agent",
                            "Mozilla/5.0 (Linux; Android 15) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Mobile Safari/537.36"
                        )
                        setRequestProperty("Accept-Language", "kn-IN,kn;q=0.9,en;q=0.8")
                    }
                    if (conn.responseCode in 200..299) {
                        val html = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                        extractNudimuttuFromHtml(html)
                    } else null
                }.getOrNull()

                if (parsed != null) {
                    prefs.edit()
                        .putString("quote_$dateKey", parsed.quoteText)
                        .putString("author_$dateKey", parsed.author)
                        .apply()
                    return@withContext parsed
                }
            }

            getFallbackForDate(date)
        }
    }

    private fun extractNudimuttuFromHtml(html: String): PrajavaniQuoteData? {
        val nudimuttuRegex = Regex(
            """ನುಡಿಮುತ್ತು.{0,600}?<[^>]+>([^<]{20,260})</[^>]+>(?:.{0,250}?<[^>]+>([^<]{2,80})</[^>]+>)?""",
            setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
        )
        val match = nudimuttuRegex.find(html)
        if (match != null) {
            val rawQuote = cleanHtmlEntities(match.groupValues[1])
            val rawAuthor = cleanHtmlEntities(match.groupValues.getOrElse(2) { "" })
            if (rawQuote.length >= 18 && !rawQuote.contains("http") && !rawQuote.contains("{")) {
                return PrajavaniQuoteData(
                    quoteText = rawQuote,
                    author = if (rawAuthor.length in 2..60 && !rawAuthor.contains("ಪ್ರಜಾವಾಣಿ")) rawAuthor else "ಪ್ರಜಾವಾಣಿ ನುಡಿಮುತ್ತು",
                    sourceLabel = "ಪ್ರಜಾವಾಣಿ Live • ನುಡಿಮುತ್ತು",
                    isLiveFetched = true
                )
            }
        }

        val blockquoteRegex = Regex(
            """<(?:blockquote|p|div)[^>]*class="[^"]*(?:quote|nudimuttu|thought)[^"]*"[^>]*>(.*?)</(?:blockquote|p|div)>""",
            setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
        )
        val bqMatch = blockquoteRegex.find(html)
        if (bqMatch != null) {
            val stripped = cleanHtmlEntities(bqMatch.groupValues[1].replace(Regex("<[^>]+>"), " "))
            if (stripped.length in 20..260 && stripped.any { it.code in 0x0C80..0x0CFF }) {
                return PrajavaniQuoteData(
                    quoteText = stripped,
                    author = "ಪ್ರಜಾವಾಣಿ ನುಡಿಮುತ್ತು",
                    sourceLabel = "ಪ್ರಜಾವಾಣಿ Live • ನುಡಿಮುತ್ತು",
                    isLiveFetched = true
                )
            }
        }
        return null
    }

    private fun cleanHtmlEntities(input: String): String {
        return input
            .replace("&quot;", "\"")
            .replace("&#34;", "\"")
            .replace("&apos;", "'")
            .replace("&#39;", "'")
            .replace("&amp;", "&")
            .replace("&nbsp;", " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }
}

@Composable
fun PrajavaniDailyQuoteCard(
    date: LocalDate,
    kannadaMode: Boolean,
    liveFetchEnabled: Boolean = true,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var quoteData by remember(date) { mutableStateOf(PrajavaniQuoteRepository.getFallbackForDate(date)) }
    var isLoading by remember(date) { mutableStateOf(true) }

    LaunchedEffect(date, liveFetchEnabled) {
        isLoading = true
        quoteData = if (liveFetchEnabled) {
            PrajavaniQuoteRepository.fetchLiveQuote(context, date, forceRefresh = false)
        } else {
            PrajavaniQuoteRepository.getFallbackForDate(date)
        }
        isLoading = false
    }

    val isQuoteSpeaking = HolidayTtsManager.isSpeakingState && HolidayTtsManager.activeSourceState == "prajavani_quote"
    val isQuotePaused = HolidayTtsManager.isPausedState && HolidayTtsManager.activeSourceState == "prajavani_quote"

    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
        ),
        modifier = modifier
            .fillMaxWidth()
            .border(
                width = 1.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                shape = RoundedCornerShape(18.dp)
            )
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(30.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f))
                    ) {
                        Icon(
                            imageVector = Icons.Default.FormatQuote,
                            contentDescription = "Prajavani Daily Quote",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(17.dp)
                        )
                    }
                    Column {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = if (kannadaMode) "ಪ್ರಜಾವಾಣಿ ನುಡಿಮುತ್ತು" else "Prajavani Quote",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Surface(
                                shape = CircleShape,
                                color = if (quoteData.isLiveFetched) Color(0xFF2E7D32).copy(alpha = 0.18f)
                                else MaterialTheme.colorScheme.secondaryContainer
                            ) {
                                Text(
                                    text = if (quoteData.isLiveFetched) "LIVE" else "ಪ್ರಜಾವಾಣಿ",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = if (quoteData.isLiveFetched) Color(0xFF66BB6A)
                                    else MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                                )
                            }
                        }
                        Text(
                            text = quoteData.sourceLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    AnimatedVisibility(
                        visible = isQuoteSpeaking || isQuotePaused,
                        enter = fadeIn(tween(160)) + scaleIn(tween(160), initialScale = 0.75f),
                        exit = fadeOut(tween(140)) + scaleOut(tween(140), targetScale = 0.75f)
                    ) {
                        Surface(
                            onClick = {
                                if (isQuoteSpeaking) HolidayTtsManager.pause()
                                else HolidayTtsManager.resume(context)
                            },
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(30.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = if (isQuoteSpeaking) Icons.Default.Pause else Icons.Default.PlayArrow,
                                    contentDescription = if (isQuoteSpeaking) "Pause quote" else "Resume quote",
                                    tint = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }



                    Surface(
                        onClick = {
                            val quoteHoliday = HolidayInfo(
                                title = "ಪ್ರಜಾವಾಣಿ ದಿನದ ನುಡಿಮುತ್ತು",
                                type = quoteData.author,
                                importance = quoteData.quoteText,
                                tradition = "",
                                symbol = HolidaySymbol.HERITAGE_EMBLEM
                            )
                            HolidayTtsManager.speakNextRandomVoice(
                                context = context,
                                holiday = quoteHoliday,
                                includeDescription = true,
                                kannadaMode = true,
                                sourceId = "prajavani_quote"
                            )
                        },
                        shape = CircleShape,
                        color = if (isQuoteSpeaking || isQuotePaused) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                        modifier = Modifier.size(30.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Default.VolumeUp,
                                contentDescription = "Read quote aloud",
                                tint = if (isQuoteSpeaking || isQuotePaused) MaterialTheme.colorScheme.onPrimary
                                else MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }

                    Surface(
                        onClick = {
                            scope.launch {
                                isLoading = true
                                quoteData = PrajavaniQuoteRepository.fetchLiveQuote(context, date, forceRefresh = true)
                                isLoading = false
                            }
                        },
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceContainerHighest,
                        modifier = Modifier.size(30.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = "Refresh live Prajavani quote",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }

            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.55f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "“${quoteData.quoteText}”",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        Text(
                            text = "— ${quoteData.author}",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun DailyPanchangaCard(
    date: LocalDate,
    kannadaMode: Boolean,
    autoExpand: Boolean = false,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val darkTheme = isSystemInDarkTheme()
    val panchanga = remember(date) { PanchangaCalculator.compute(date) }
    val visualTheme = remember(panchanga, darkTheme) { resolvePanchangaVisual(panchanga, darkTheme) }
    var expanded by remember(autoExpand) { mutableStateOf(autoExpand) }

    val infiniteTransition = rememberInfiniteTransition(label = "PanchangaSymbolAnim")
    val symbolScale by infiniteTransition.animateFloat(
        initialValue = 0.93f,
        targetValue = 1.10f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "PanchangaPulse"
    )
    val slowSpin by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 12000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "PanchangaSpin"
    )

    Card(
        onClick = { expanded = !expanded },
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.72f)
        ),
        modifier = modifier
            .fillMaxWidth()
            .animateContentSize(
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = Spring.StiffnessMediumLow
                )
            )
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Header row: Dynamic Lunar/Panchanga Emblem + Title + Pause/Speaker/Stop + Expand chevron
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(9.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(visualTheme.accentColor.copy(alpha = 0.20f))
                            .border(1.dp, visualTheme.accentColor.copy(alpha = 0.45f), CircleShape)
                    ) {
                        Icon(
                            imageVector = visualTheme.icon,
                            contentDescription = "Panchanga Symbol",
                            tint = visualTheme.accentColor,
                            modifier = Modifier
                                .size(20.dp)
                                .graphicsLayer {
                                    scaleX = symbolScale
                                    scaleY = symbolScale
                                    if (panchanga.tithiEn.startsWith("Purnima") || panchanga.pakshaEn.startsWith("Shukla")) {
                                        rotationZ = slowSpin
                                    }
                                }
                        )
                    }
                    Column {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Text(
                                text = if (kannadaMode) "ದೈನಂದಿನ ಪಂಚಾಂಗ" else "Daily Panchanga",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                            Text(
                                text = visualTheme.badgeSymbol,
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                        Text(
                            text = if (kannadaMode) "${panchanga.samvatsaraKn} • ${panchanga.masaKn} ಮಾಸ"
                            else "${panchanga.samvatsaraEn} • ${panchanga.masaEn} Masa",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                val isPanchangaSpeaking = HolidayTtsManager.isSpeakingState && HolidayTtsManager.activeSourceState == "panchanga"
                val isPanchangaPaused = HolidayTtsManager.isPausedState && HolidayTtsManager.activeSourceState == "panchanga"

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    AnimatedVisibility(
                        visible = isPanchangaSpeaking || isPanchangaPaused,
                        enter = fadeIn(tween(160)) + scaleIn(tween(160), initialScale = 0.75f),
                        exit = fadeOut(tween(140)) + scaleOut(tween(140), targetScale = 0.75f)
                    ) {
                        Surface(
                            onClick = {
                                if (isPanchangaSpeaking) HolidayTtsManager.pause()
                                else HolidayTtsManager.resume(context)
                            },
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(32.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = if (isPanchangaSpeaking) Icons.Default.Pause else Icons.Default.PlayArrow,
                                    contentDescription = if (isPanchangaSpeaking) "Pause Panchanga" else "Resume Panchanga",
                                    tint = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }

                    Surface(
                        onClick = {
                            val summaryHoliday = HolidayInfo(
                                title = if (kannadaMode) "ದೈನಂದಿನ ಪಂಚಾಂಗ" else "Daily Panchanga",
                                type = if (kannadaMode) "${panchanga.pakshaKn}, ${panchanga.tithiKn}"
                                else "${panchanga.pakshaEn}, ${panchanga.tithiEn}",
                                importance = if (kannadaMode) {
                                    "${panchanga.varaKn}. ನಕ್ಷತ್ರ: ${panchanga.nakshatraKn}. ಯೋಗ: ${panchanga.yogaKn}. ಕರಣ: ${panchanga.karanaKn}."
                                } else {
                                    "${panchanga.varaEn}. Nakshatra: ${panchanga.nakshatraEn}. Yoga: ${panchanga.yogaEn}. Karana: ${panchanga.karanaEn}."
                                },
                                tradition = if (kannadaMode) "ರಾಹು ಕಾಲ: ${panchanga.rahuKala}"
                                else "Rahu Kala: ${panchanga.rahuKala}",
                                symbol = HolidaySymbol.NEW_YEAR_SPARK
                            )
                            HolidayTtsManager.speakNextRandomVoice(
                                context = context,
                                holiday = summaryHoliday,
                                includeDescription = true,
                                kannadaMode = kannadaMode,
                                sourceId = "panchanga"
                            )
                        },
                        shape = CircleShape,
                        color = if (isPanchangaSpeaking || isPanchangaPaused) MaterialTheme.colorScheme.secondary
                        else visualTheme.accentColor.copy(alpha = 0.18f),
                        modifier = Modifier.size(32.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Default.VolumeUp,
                                contentDescription = if (isPanchangaSpeaking || isPanchangaPaused) "Switch voice" else "Read Panchanga aloud",
                                tint = if (isPanchangaSpeaking || isPanchangaPaused) MaterialTheme.colorScheme.onSecondary
                                else visualTheme.accentColor,
                                modifier = Modifier.size(17.dp)
                            )
                        }
                    }

                    AnimatedVisibility(
                        visible = isPanchangaSpeaking || isPanchangaPaused,
                        enter = fadeIn(tween(160)) + scaleIn(tween(160), initialScale = 0.75f),
                        exit = fadeOut(tween(140)) + scaleOut(tween(140), targetScale = 0.75f)
                    ) {
                        Surface(
                            onClick = { HolidayTtsManager.stop() },
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.errorContainer,
                            modifier = Modifier.size(32.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Default.Stop,
                                    contentDescription = "Stop reading",
                                    tint = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }

                    Icon(
                        imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = if (expanded) "Collapse Panchanga" else "Expand Muhurta timings",
                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            // Clean 2x2 Grid for all 4 Panchanga Limbs (prevents horizontal clipping on Holiday dates)
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    PanchangaPillChip(
                        icon = if (panchanga.pakshaEn.startsWith("Shukla")) Icons.Default.WbSunny else Icons.Default.DarkMode,
                        iconTint = visualTheme.accentColor,
                        label = if (kannadaMode) "ತಿಥಿ" else "Tithi",
                        value = if (kannadaMode) "${panchanga.pakshaKn.substringBefore(" ")} ${panchanga.tithiKn}"
                        else "${panchanga.pakshaEn.substringBefore(" ")} ${panchanga.tithiEn}",
                        modifier = Modifier.weight(1f)
                    )
                    PanchangaPillChip(
                        icon = Icons.Default.Star,
                        iconTint = if (darkTheme) Color(0xFFCE93D8) else Color(0xFF7B1FA2),
                        label = if (kannadaMode) "ನಕ್ಷತ್ರ" else "Nakshatra",
                        value = if (kannadaMode) panchanga.nakshatraKn else panchanga.nakshatraEn,
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    PanchangaPillChip(
                        icon = Icons.Default.Spa,
                        iconTint = if (darkTheme) Color(0xFF81C784) else Color(0xFF2E7D32),
                        label = if (kannadaMode) "ಯೋಗ" else "Yoga",
                        value = if (kannadaMode) panchanga.yogaKn else panchanga.yogaEn,
                        modifier = Modifier.weight(1f)
                    )
                    PanchangaPillChip(
                        icon = Icons.Default.Timelapse,
                        iconTint = if (darkTheme) Color(0xFF4DD0E1) else Color(0xFF00838F),
                        label = if (kannadaMode) "ಕರಣ" else "Karana",
                        value = if (kannadaMode) panchanga.karanaKn else panchanga.karanaEn,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // Expanded Auspicious / Inauspicious Timings with icons
            if (expanded) {
                HorizontalDivider(
                    color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.14f)
                )
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    PanchangaTimingRow(
                        icon = Icons.Default.Today,
                        title = if (kannadaMode) "ವಾರ (Vara)" else "Vara",
                        time = if (kannadaMode) panchanga.varaKn else panchanga.varaEn,
                        highlight = false
                    )
                    PanchangaTimingRow(
                        icon = Icons.Default.Verified,
                        title = if (kannadaMode) "ಅಭಿಜಿತ್ ಮುಹೂರ್ತ (ಶುಭ)" else "Abhijit Muhurta (Auspicious)",
                        time = panchanga.abhijitMuhurta,
                        highlight = true
                    )
                    PanchangaTimingRow(
                        icon = Icons.Default.Schedule,
                        title = if (kannadaMode) "ರಾಹು ಕಾಲ" else "Rahu Kala",
                        time = panchanga.rahuKala,
                        highlight = false
                    )
                    PanchangaTimingRow(
                        icon = Icons.Default.HourglassBottom,
                        title = if (kannadaMode) "ಯಮಗಂಡ ಕಾಲ" else "Yamaganda",
                        time = panchanga.yamaganda,
                        highlight = false
                    )
                    PanchangaTimingRow(
                        icon = Icons.Default.AccessTime,
                        title = if (kannadaMode) "ಗುಳಿಕ ಕಾಲ" else "Gulika Kala",
                        time = panchanga.gulikaKala,
                        highlight = false
                    )
                }
            }
        }
    }
}

@Composable
private fun PanchangaPillChip(
    icon: ImageVector,
    iconTint: Color,
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.55f),
        modifier = modifier
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = iconTint,
                    modifier = Modifier.size(12.dp)
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = iconTint,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1
                )
            }
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun PanchangaTimingRow(
    icon: ImageVector,
    title: String,
    time: String,
    highlight: Boolean
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (highlight) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.75f),
                modifier = Modifier.size(13.dp)
            )
            Text(
                text = title,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = if (highlight) FontWeight.Bold else FontWeight.Medium,
                color = if (highlight) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f)
            )
        }
        Text(
            text = time,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = if (highlight) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.onSecondaryContainer
        )
    }
}

data class HolidayVoiceProfile(
    val id: Int,
    val name: String,
    val pitch: Float,
    val speechRate: Float,
    val chimeHz: List<Double>
)

private val TWENTY_HOLIDAY_VOICES = listOf(
    HolidayVoiceProfile(1, "Warm Narrator", 0.96f, 0.96f, listOf(523.25, 659.25)),
    HolidayVoiceProfile(2, "Crisp Broadcast", 1.04f, 1.05f, listOf(587.33, 739.99)),
    HolidayVoiceProfile(3, "Calm Storyteller", 0.90f, 0.90f, listOf(440.00, 554.37)),
    HolidayVoiceProfile(4, "Bright Morning", 1.14f, 1.03f, listOf(659.25, 880.00)),
    HolidayVoiceProfile(5, "Deep Documentary", 0.80f, 0.92f, listOf(392.00, 493.88)),
    HolidayVoiceProfile(6, "Gentle Guide", 1.08f, 0.94f, listOf(523.25, 783.99)),
    HolidayVoiceProfile(7, "Studio Host", 1.00f, 1.08f, listOf(622.25, 783.99)),
    HolidayVoiceProfile(8, "Festive Chime", 1.18f, 1.01f, listOf(698.46, 880.00)),
    HolidayVoiceProfile(9, "Evening Calm", 0.86f, 0.88f, listOf(415.30, 523.25)),
    HolidayVoiceProfile(10, "Expressive Reader", 1.12f, 0.98f, listOf(554.37, 659.25)),
    HolidayVoiceProfile(11, "Classic Radio", 0.92f, 1.03f, listOf(493.88, 659.25)),
    HolidayVoiceProfile(12, "Soft Melody", 1.16f, 0.92f, listOf(587.33, 880.00)),
    HolidayVoiceProfile(13, "Clear Presenter", 1.02f, 1.00f, listOf(523.25, 698.46)),
    HolidayVoiceProfile(14, "Heritage Tone", 0.84f, 0.94f, listOf(392.00, 587.33)),
    HolidayVoiceProfile(15, "Lively Spark", 1.22f, 1.07f, listOf(659.25, 987.77)),
    HolidayVoiceProfile(16, "Serene Bell", 0.94f, 0.89f, listOf(466.16, 622.25)),
    HolidayVoiceProfile(17, "Podcast Voice", 0.98f, 1.06f, listOf(554.37, 739.99)),
    HolidayVoiceProfile(18, "Sunny Greeting", 1.20f, 0.99f, listOf(698.46, 1046.50)),
    HolidayVoiceProfile(19, "Velvet Low", 0.78f, 0.91f, listOf(349.23, 440.00)),
    HolidayVoiceProfile(20, "Crystal Echo", 1.10f, 0.96f, listOf(622.25, 932.33))
)

/**
 * Singleton pre-warmed TTS engine so switching voices or tapping Speak has zero cold-start lag.
 */
data class RashiSign(
    val index: Int,
    val apiSlug: String,
    val nameEn: String,
    val subtitleEn: String,
    val nameKn: String,
    val elementEn: String,
    val elementKn: String,
    val accentColor: Color,
    val luckyColorEn: String,
    val luckyColorKn: String,
    val luckyNumber: Int
)

data class LiveRashiState(
    val rashi: RashiSign,
    val forecastEn: String,
    val forecastKn: String,
    val luckyColorEn: String,
    val luckyColorKn: String,
    val luckyNumber: Int,
    val sourceLabel: String,
    val isLive: Boolean
)

object DailyRashiRepository {
    private const val PREFS_NAME = "daily_rashi_live_prefs"

    val allRashis = listOf(
        RashiSign(0, "aries", "Mesha", "Aries", "ಮೇಷ", "Fire", "ಅಗ್ನಿ", Color(0xFFE53935), "Crimson Red", "ಕೆಂಪು", 9),
        RashiSign(1, "taurus", "Vrishabha", "Taurus", "ವೃಷಭ", "Earth", "ಭೂಮಿ", Color(0xFF2E7D32), "Emerald Green", "ಹಸಿರು", 6),
        RashiSign(2, "gemini", "Mithuna", "Gemini", "ಮಿಥುನ", "Air", "ವಾಯು", Color(0xFFF9A825), "Saffron Yellow", "ಹಳದಿ", 5),
        RashiSign(3, "cancer", "Karka", "Cancer", "ಕಟಕ", "Water", "ಜಲ", Color(0xFF00838F), "Pearl White", "ಬಿಳಿ", 2),
        RashiSign(4, "leo", "Simha", "Leo", "ಸಿಂಹ", "Fire", "ಅಗ್ನಿ", Color(0xFFEF6C00), "Royal Gold", "ಕೇಸರಿ", 1),
        RashiSign(5, "virgo", "Kanya", "Virgo", "ಕನ್ಯಾ", "Earth", "ಭೂಮಿ", Color(0xFF388E3C), "Olive Green", "ತಿಳಿ ಹಸಿರು", 5),
        RashiSign(6, "libra", "Tula", "Libra", "ತುಲಾ", "Air", "ವಾಯು", Color(0xFF1E88E5), "Sky Blue", "ಆಕಾಶ ನೀಲಿ", 6),
        RashiSign(7, "scorpio", "Vrishchika", "Scorpio", "ವೃಶ್ಚಿಕ", "Water", "ಜಲ", Color(0xFF8E24AA), "Deep Maroon", "ಗಾಢ ಕೆಂಪು", 9),
        RashiSign(8, "sagittarius", "Dhanu", "Sagittarius", "ಧನು", "Fire", "ಅಗ್ನಿ", Color(0xFFD84315), "Turmeric Gold", "ಅರಿಶಿನ ಹಳದಿ", 3),
        RashiSign(9, "capricorn", "Makara", "Capricorn", "ಮಕರ", "Earth", "ಭೂಮಿ", Color(0xFF3949AB), "Indigo Blue", "ನೀಲಿ", 8),
        RashiSign(10, "aquarius", "Kumbha", "Aquarius", "ಕುಂಭ", "Air", "ವಾಯು", Color(0xFF0277BD), "Electric Cyan", "ನೀಲಮಣಿ", 8),
        RashiSign(11, "pisces", "Meena", "Pisces", "ಮೀನ", "Water", "ಜಲ", Color(0xFF6A1B9A), "Lotus Yellow", "ಹಳದಿ", 3)
    )

    private val fallbackPredictionsEn = listOf(
        "Mars energizes your initiatives today; channel bold momentum into structured goals and constructive dialogue with elders.",
        "Venus favors steady financial planning and domestic harmony. Patience in key conversations brings lasting clarity.",
        "Mercury sharpens your intellect and communication. Favorable day for study, writing, and verifying important details.",
        "Lunar intuition guides personal and family decisions. Prioritize restful routines and balanced emotional expression.",
        "Solar confidence elevates leadership and creative visibility. Mentors and peers respond well to clear, generous direction.",
        "Analytical precision helps resolve pending tasks smoothly. Organize your schedule to preserve calm evening focus.",
        "Balanced diplomacy strengthens partnerships and creative collaboration. Weigh options calmly before committing.",
        "Focused determination uncovers practical solutions to complex tasks. Trust disciplined insight over impulsive action.",
        "Jupiter expands optimism, higher learning, and long-range vision. Encouraging news arrives through trusted contacts.",
        "Saturn rewards steady discipline and methodical effort. Long-term responsibilities move forward with solid recognition.",
        "Innovative thinking sparks fresh breakthroughs with peers. Stay adaptable while refining practical execution steps.",
        "Compassionate wisdom and calm reflection illuminate your path today. Creative and spiritual pursuits bring peace."
    )

    private val fallbackPredictionsKn = listOf(
        "ಮಂಗಳ ಗ್ರಹದ ಅನುಗ್ರಹದಿಂದ ಹೊಸ ಉತ್ಸಾಹ ಮತ್ತು ಕಾರ್ಯಸಿದ್ಧಿ ದೊರೆಯಲಿದೆ. ಹಿರಿಯರ ಸಲಹೆಯೊಂದಿಗೆ ಯೋಜಿತವಾಗಿ ಮುಂದುವರಿಯಿರಿ.",
        "ಶುಕ್ರನ ಶುಭ ದೃಷ್ಟಿಯಿಂದ ಆರ್ಥಿಕ ಸ್ಥಿರತೆ ಮತ್ತು ಕೌಟುಂಬಿಕ ಸಂತೋಷ ಹೆಚ್ಚಾಗುತ್ತದೆ. ಶಾಂತ ಸಂವಾದದಿಂದ ಕಾರ್ಯಗಳು ಸುಗಮವಾಗುತ್ತವೆ.",
        "ಬುಧ ಗ್ರಹದ ಪ್ರಭಾವದಿಂದ ಬುದ್ಧಿಶಕ್ತಿ ಮತ್ತು ಸಂವಹನ ಕೌಶಲ್ಯ ವೃದ್ಧಿಸುತ್ತದೆ. ಅಧ್ಯಯನ ಮತ್ತು ದಾಖಲೆಗಳ ಪರಿಶೀಲನೆಗೆ ಉತ್ತಮ ದಿನ.",
        "ಚಂದ್ರನ ಅನುಗ್ರಹದಿಂದ ಮನಸ್ಸಿಗೆ ಸ್ಪಷ್ಟತೆ ಮತ್ತು ನೆಮ್ಮದಿ ಸಿಗಲಿದೆ. ಆರೋಗ್ಯಕರ ದಿನಚರಿ ಮತ್ತು ವಿಶ್ರಾಂತಿಗೆ ಆದ್ಯತೆ ನೀಡಿ.",
        "ಸೂರ್ಯನ ತೇಜಸ್ಸಿನಿಂದ ವೃತ್ತಿರಂಗದಲ್ಲಿ ನಾಯಕತ್ವ ಗುಣ ಮೆಚ್ಚುಗೆ ಪಡೆಯುತ್ತದೆ. ಹಿರಿಯರ ಮಾರ್ಗದರ್ಶನದಿಂದ ಯಶಸ್ಸು ಲಭಿಸಲಿದೆ.",
        "ಸೂಕ್ಷ್ಮ ಪರಿಶೀಲನೆ ಮತ್ತು ಶ್ರದ್ಧೆಯಿಂದ ಬಾಕಿ ಇರುವ ಜವಾಬ್ದಾರಿಗಳು ಪೂರ್ಣಗೊಳ್ಳುತ್ತವೆ. ಸಂಜೆಯ ವಿಶ್ರಾಂತಿಗಾಗಿ ಸಮಯ ಮೀಸಲಿಡಿ.",
        "ಸಮತೋಲಿತ ನಿರ್ಧಾರಗಳು ಮತ್ತು ಸಹಕಾರದಿಂದ ಶುಭ ಫಲಗಳು ದೊರೆಯುತ್ತವೆ. ಕಲೆ ಮತ್ತು ಅಧ್ಯಯನದಲ್ಲಿ ಏಕಾಗ್ರತೆ ಹೆಚ್ಚಾಗಲಿದೆ.",
        "ದೃಢ ಸಂಕಲ್ಪದಿಂದ ಕಠಿಣ ಸವಾಲುಗಳನ್ನು ಯಶಸ್ವಿಯಾಗಿ ಜಯಿಸುವಿರಿ. ಪ್ರಾಯೋಗಿಕ ಯೋಜನೆಗಳೊಂದಿಗೆ ಮುಂದುವರಿಯುವುದರಿಂದ ಲಾಭವಾಗುತ್ತದೆ.",
        "ಗುರು ಗ್ರಹದ ಅನುಗ್ರಹದಿಂದ ಜ್ಞಾನಾರ್ಜನೆ ಮತ್ತು ಶುಭ ಸುದ್ದಿಗಳು ದೊರೆಯಲಿವೆ. ದೂರದ ಮಿತ್ರರು ಅಥವಾ ಬಂಧುಗಳಿಂದ ಸಹಕಾರ ಸಿಗಲಿದೆ.",
        "ಶನಿ ಗ್ರಹದ ಶಿಸ್ತಿನ ಫಲವಾಗಿ ನಿರಂತರ ಪರಿಶ್ರಮಕ್ಕೆ ಸೂಕ್ತ ಮನ್ನಣೆ ದೊರೆಯುತ್ತದೆ. ದೀರ್ಘಕಾಲೀನ ಯೋಜನೆಗಳು ಯಶಸ್ವಿಯಾಗುತ್ತವೆ.",
        "ನವೀನ ಆಲೋಚನೆಗಳಿಗೆ ಸಹೋದ್ಯೋಗಿಗಳಿಂದ ಮೆಚ್ಚುಗೆ ವ್ಯಕ್ತವಾಗುತ್ತದೆ. ರಚನಾತ್ಮಕ ಸಲಹೆಗಳನ್ನು ಅಳವಡಿಸಿಕೊಂಡು ಪ್ರಗತಿ ಸಾಧಿಸಿ.",
        "ದಯೆ, ಅಂತಃಪ್ರಜ್ಞೆ ಮತ್ತು ಆಧ್ಯಾತ್ಮಿಕ ಶಾಂತಿ ಇಂದಿನ ನಿರ್ಧಾರಗಳಿಗೆ ದಾರಿದೀಪವಾಗಲಿದೆ. ಏಕಾಗ್ರ ಚಿಂತನೆಯಿಂದ ಗುರಿ ಸ್ಪಷ್ಟವಾಗುತ್ತದೆ."
    )

    fun getCachedOrFallback(context: Context, rashiIndex: Int, date: LocalDate): LiveRashiState {
        val safeIdx = rashiIndex.coerceIn(0, allRashis.lastIndex)
        val rashi = allRashis[safeIdx]
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val dateKey = date.toString()
        val key = "${dateKey}_${rashi.index}"

        val daySeed = (date.dayOfYear + date.year * 7 + rashi.index * 3) % allRashis.size
        val defaultEn = fallbackPredictionsEn[daySeed]
        val defaultKn = fallbackPredictionsKn[daySeed]

        val savedEn = prefs.getString("en_$key", null)
        val savedKn = prefs.getString("kn_$key", null)
        val savedColorEn = prefs.getString("colorEn_$key", rashi.luckyColorEn) ?: rashi.luckyColorEn
        val savedColorKn = prefs.getString("colorKn_$key", rashi.luckyColorKn) ?: rashi.luckyColorKn
        val savedNum = prefs.getInt("num_$key", rashi.luckyNumber)
        val savedSource = prefs.getString("src_$key", "Vedic Almanac") ?: "Vedic Almanac"

        return if (!savedEn.isNullOrBlank()) {
            LiveRashiState(
                rashi = rashi,
                forecastEn = savedEn,
                forecastKn = savedKn?.ifBlank { defaultKn } ?: defaultKn,
                luckyColorEn = savedColorEn,
                luckyColorKn = savedColorKn,
                luckyNumber = savedNum,
                sourceLabel = savedSource,
                isLive = true
            )
        } else {
            LiveRashiState(
                rashi = rashi,
                forecastEn = defaultEn,
                forecastKn = defaultKn,
                luckyColorEn = rashi.luckyColorEn,
                luckyColorKn = rashi.luckyColorKn,
                luckyNumber = rashi.luckyNumber,
                sourceLabel = "Vedic Almanac",
                isLive = false
            )
        }
    }

    suspend fun fetchLiveRashi(
        context: Context,
        rashiIndex: Int,
        date: LocalDate,
        forceRefresh: Boolean = false
    ): LiveRashiState {
        return kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            val safeIdx = rashiIndex.coerceIn(0, allRashis.lastIndex)
            val rashi = allRashis[safeIdx]
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val dateKey = date.toString()
            val key = "${dateKey}_${rashi.index}"

            if (!forceRefresh) {
                val existing = prefs.getString("en_$key", null)
                if (!existing.isNullOrBlank()) {
                    return@withContext getCachedOrFallback(context, safeIdx, date)
                }
            }

            val daySeed = (date.dayOfYear + date.year * 7 + rashi.index * 3) % allRashis.size
            val fallbackKn = fallbackPredictionsKn[daySeed]

            var liveEn: String? = null
            var liveColorEn = rashi.luckyColorEn
            var liveNum = rashi.luckyNumber
            var sourceName = "FreeHoroscopeAPI"

            // Primary Source 1: FreeHoroscopeAPI official daily endpoint (no API key required)
            runCatching {
                val urlStr = "https://freehoroscopeapi.com/api/v1/get-horoscope/daily?sign=${rashi.apiSlug}"
                val conn = (java.net.URL(urlStr).openConnection() as java.net.HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 6500
                    readTimeout = 6500
                    setRequestProperty("Accept", "application/json")
                    setRequestProperty("User-Agent", "Md3CalendarApp/1.0")
                }
                if (conn.responseCode in 200..299) {
                    val raw = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                    val root = org.json.JSONObject(raw)
                    val dataObj = root.optJSONObject("data") ?: root
                    val text = dataObj.optString("horoscope", "").trim()
                    if (text.length > 20) {
                        liveEn = text
                        sourceName = "Astrology Live"
                    }
                }
            }

            // Secondary / Vedic Enricher Source 2: KundliDost Vedic Rashi endpoint (lucky number, color & Vedic reading)
            runCatching {
                val urlStr = "https://api.kundlidost.in/api/horoscope/public/${rashi.index}?lang=en&date=$dateKey"
                val conn = (java.net.URL(urlStr).openConnection() as java.net.HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 6500
                    readTimeout = 6500
                    setRequestProperty("Accept", "application/json")
                    setRequestProperty("User-Agent", "Md3CalendarApp/1.0")
                }
                if (conn.responseCode in 200..299) {
                    val raw = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                    val root = org.json.JSONObject(raw)
                    val dataObj = root.optJSONObject("data") ?: root
                    val vedicText = dataObj.optString("horoscope", "")
                        .ifBlank { dataObj.optString("prediction", "") }
                        .ifBlank { dataObj.optString("reading", "") }
                        .trim()
                    if (liveEn.isNullOrBlank() && vedicText.length > 20) {
                        liveEn = vedicText
                        sourceName = "Vedic Live"
                    }
                    val col = dataObj.optString("luckyColor", "")
                        .ifBlank { dataObj.optString("lucky_color", "") }
                        .ifBlank { dataObj.optString("color", "") }
                        .trim()
                    if (col.isNotBlank()) {
                        liveColorEn = col.replaceFirstChar { it.uppercase() }
                    }
                    val num = dataObj.optInt("luckyNumber", dataObj.optInt("lucky_number", 0))
                    if (num in 1..99) {
                        liveNum = num
                    }
                }
            }

            if (!liveEn.isNullOrBlank()) {
                prefs.edit()
                    .putString("en_$key", liveEn)
                    .putString("kn_$key", fallbackKn)
                    .putString("colorEn_$key", liveColorEn)
                    .putString("colorKn_$key", rashi.luckyColorKn)
                    .putInt("num_$key", liveNum)
                    .putString("src_$key", sourceName)
                    .apply()
            }

            getCachedOrFallback(context, safeIdx, date)
        }
    }
}

@Composable
fun RashiVectorSymbol(
    rashiIndex: Int,
    tint: Color,
    animated: Boolean = false,
    modifier: Modifier = Modifier
) {
    val infiniteTransition = rememberInfiniteTransition(label = "RashiCelestialMotion_${rashiIndex % 12}")
    val phase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 3600, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "RashiPhase"
    )
    val breathe by infiniteTransition.animateFloat(
        initialValue = 0.92f,
        targetValue = 1.08f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1800, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "RashiBreathe"
    )

    val p = if (animated) phase else 0f
    val b = if (animated) breathe else 1f
    val sign = rashiIndex % 12

    val sx = if (!animated) 1f else when (sign) {
        0 -> b
        1 -> 1f + (b - 1f) * 0.6f
        5 -> b
        else -> 1f
    }
    val sy = if (!animated) 1f else when (sign) {
        0 -> b
        1 -> 1f + (b - 1f) * 0.6f
        7 -> b
        else -> 1f
    }
    val rotZ = if (!animated) 0f else when (sign) {
        3 -> kotlin.math.sin(p * Math.PI * 2).toFloat() * 10f
        4 -> p * 90f
        6 -> kotlin.math.sin(p * Math.PI * 2).toFloat() * 12f
        9 -> kotlin.math.cos(p * Math.PI * 2).toFloat() * 8f
        11 -> kotlin.math.sin(p * Math.PI * 2).toFloat() * 14f
        else -> 0f
    }
    val tx = if (!animated) 0f else when (sign) {
        2 -> kotlin.math.sin(p * Math.PI * 2).toFloat() * 2.5f
        8 -> kotlin.math.sin(p * Math.PI * 2).toFloat() * 2.5f
        else -> 0f
    }
    val ty = if (!animated) 0f else when (sign) {
        8 -> -kotlin.math.sin(p * Math.PI * 2).toFloat() * 2.5f
        10 -> kotlin.math.sin(p * Math.PI * 4).toFloat() * 2.2f
        else -> 0f
    }

    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        androidx.compose.foundation.Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val cx = w * 0.5f
            val cy = h * 0.5f
            if (animated) {
                drawCircle(
                    color = tint.copy(alpha = 0.24f),
                    radius = (w * 0.46f) * b,
                    center = androidx.compose.ui.geometry.Offset(cx, cy),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.1.dp.toPx())
                )
                val orbitAngle = p * Math.PI * 2.0
                val orbR = w * 0.45f
                drawCircle(
                    color = tint,
                    radius = 1.8.dp.toPx(),
                    center = androidx.compose.ui.geometry.Offset(
                        cx + (kotlin.math.cos(orbitAngle) * orbR).toFloat(),
                        cy + (kotlin.math.sin(orbitAngle) * orbR).toFloat()
                    )
                )
            }
        }

        androidx.compose.foundation.Canvas(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer(
                    scaleX = sx,
                    scaleY = sy,
                    rotationZ = rotZ,
                    translationX = tx,
                    translationY = ty
                )
        ) {
            val w = size.width
            val h = size.height
            val cx = w * 0.5f
            val cy = h * 0.5f
            val stroke = androidx.compose.ui.graphics.drawscope.Stroke(
                width = 2.0.dp.toPx(),
                cap = androidx.compose.ui.graphics.StrokeCap.Round,
                join = androidx.compose.ui.graphics.StrokeJoin.Round
            )

            when (sign) {
                0 -> {
                    // Mesha (Aries): Twin Ram Horns + Spark Crown
                    val path = androidx.compose.ui.graphics.Path().apply {
                        moveTo(cx, h * 0.84f)
                        lineTo(cx, h * 0.34f)
                        cubicTo(cx, h * 0.14f, w * 0.16f, h * 0.15f, w * 0.23f, h * 0.43f)
                        moveTo(cx, h * 0.34f)
                        cubicTo(cx, h * 0.14f, w * 0.84f, h * 0.15f, w * 0.77f, h * 0.43f)
                    }
                    drawPath(path, tint, style = stroke)
                    drawCircle(tint, radius = 1.6.dp.toPx(), center = androidx.compose.ui.geometry.Offset(cx, h * 0.20f))
                }
                1 -> {
                    // Vrishabha (Taurus): Sacred Bull Horns + Inner Solar Core
                    drawCircle(tint, radius = w * 0.23f, center = androidx.compose.ui.geometry.Offset(cx, h * 0.62f), style = stroke)
                    drawCircle(tint.copy(alpha = 0.45f), radius = w * 0.08f, center = androidx.compose.ui.geometry.Offset(cx, h * 0.62f))
                    val horns = androidx.compose.ui.graphics.Path().apply {
                        moveTo(w * 0.22f, h * 0.20f)
                        cubicTo(w * 0.24f, h * 0.43f, w * 0.76f, h * 0.43f, w * 0.78f, h * 0.20f)
                    }
                    drawPath(horns, tint, style = stroke)
                }
                2 -> {
                    // Mithuna (Gemini): Celestial Twin Pillars + Star Nodes
                    drawLine(tint, androidx.compose.ui.geometry.Offset(w * 0.24f, h * 0.22f), androidx.compose.ui.geometry.Offset(w * 0.76f, h * 0.22f), stroke.width, stroke.cap)
                    drawLine(tint, androidx.compose.ui.geometry.Offset(w * 0.24f, h * 0.78f), androidx.compose.ui.geometry.Offset(w * 0.76f, h * 0.78f), stroke.width, stroke.cap)
                    drawLine(tint, androidx.compose.ui.geometry.Offset(w * 0.38f, h * 0.22f), androidx.compose.ui.geometry.Offset(w * 0.38f, h * 0.78f), stroke.width, stroke.cap)
                    drawLine(tint, androidx.compose.ui.geometry.Offset(w * 0.62f, h * 0.22f), androidx.compose.ui.geometry.Offset(w * 0.62f, h * 0.78f), stroke.width, stroke.cap)
                    drawCircle(tint, radius = 1.5.dp.toPx(), center = androidx.compose.ui.geometry.Offset(w * 0.38f, h * 0.50f))
                    drawCircle(tint, radius = 1.5.dp.toPx(), center = androidx.compose.ui.geometry.Offset(w * 0.62f, h * 0.50f))
                }
                3 -> {
                    // Karka (Cancer): Interlocking Lunar Crab Claws
                    drawCircle(tint, radius = w * 0.13f, center = androidx.compose.ui.geometry.Offset(w * 0.34f, h * 0.40f), style = stroke)
                    drawCircle(tint, radius = w * 0.13f, center = androidx.compose.ui.geometry.Offset(w * 0.66f, h * 0.60f), style = stroke)
                    val arcs = androidx.compose.ui.graphics.Path().apply {
                        moveTo(w * 0.34f, h * 0.27f)
                        quadraticTo(w * 0.72f, h * 0.22f, w * 0.82f, h * 0.46f)
                        moveTo(w * 0.66f, h * 0.73f)
                        quadraticTo(w * 0.28f, h * 0.78f, w * 0.18f, h * 0.54f)
                    }
                    drawPath(arcs, tint, style = stroke)
                }
                4 -> {
                    // Simha (Leo): Royal Lion Crest + Solar Rays
                    drawCircle(tint, radius = w * 0.16f, center = androidx.compose.ui.geometry.Offset(w * 0.33f, h * 0.63f), style = stroke)
                    val mane = androidx.compose.ui.graphics.Path().apply {
                        moveTo(w * 0.45f, h * 0.54f)
                        cubicTo(w * 0.42f, h * 0.16f, w * 0.78f, h * 0.18f, w * 0.72f, h * 0.58f)
                        quadraticTo(w * 0.68f, h * 0.80f, w * 0.84f, h * 0.75f)
                    }
                    drawPath(mane, tint, style = stroke)
                    drawCircle(tint, radius = 1.6.dp.toPx(), center = androidx.compose.ui.geometry.Offset(w * 0.33f, h * 0.63f))
                }
                5 -> {
                    // Kanya (Virgo): Harvest Sheaf Emblem + Star Blossom
                    val path = androidx.compose.ui.graphics.Path().apply {
                        moveTo(w * 0.20f, h * 0.28f)
                        lineTo(w * 0.20f, h * 0.72f)
                        moveTo(w * 0.20f, h * 0.36f)
                        quadraticTo(w * 0.38f, h * 0.22f, w * 0.42f, h * 0.44f)
                        lineTo(w * 0.42f, h * 0.72f)
                        moveTo(w * 0.42f, h * 0.36f)
                        quadraticTo(w * 0.60f, h * 0.22f, w * 0.64f, h * 0.44f)
                        lineTo(w * 0.64f, h * 0.76f)
                        quadraticTo(w * 0.64f, h * 0.86f, w * 0.82f, h * 0.64f)
                    }
                    drawPath(path, tint, style = stroke)
                    drawCircle(tint, radius = 1.4.dp.toPx(), center = androidx.compose.ui.geometry.Offset(w * 0.78f, h * 0.28f))
                }
                6 -> {
                    // Tula (Libra): Celestial Balanced Scales + Solar Arc
                    drawLine(tint, androidx.compose.ui.geometry.Offset(w * 0.18f, h * 0.74f), androidx.compose.ui.geometry.Offset(w * 0.82f, h * 0.74f), stroke.width, stroke.cap)
                    val beam = androidx.compose.ui.graphics.Path().apply {
                        moveTo(w * 0.18f, h * 0.54f)
                        lineTo(w * 0.36f, h * 0.54f)
                        arcTo(
                            rect = androidx.compose.ui.geometry.Rect(w * 0.34f, h * 0.28f, w * 0.66f, h * 0.60f),
                            startAngleDegrees = 180f,
                            sweepAngleDegrees = 180f,
                            forceMoveTo = false
                        )
                        lineTo(w * 0.82f, h * 0.54f)
                    }
                    drawPath(beam, tint, style = stroke)
                }
                7 -> {
                    // Vrishchika (Scorpio): Scorpion M + Sharp Stinger Tail
                    val path = androidx.compose.ui.graphics.Path().apply {
                        moveTo(w * 0.18f, h * 0.28f)
                        lineTo(w * 0.18f, h * 0.70f)
                        moveTo(w * 0.18f, h * 0.36f)
                        quadraticTo(w * 0.36f, h * 0.22f, w * 0.40f, h * 0.44f)
                        lineTo(w * 0.40f, h * 0.70f)
                        moveTo(w * 0.40f, h * 0.36f)
                        quadraticTo(w * 0.58f, h * 0.22f, w * 0.62f, h * 0.44f)
                        lineTo(w * 0.62f, h * 0.72f)
                        quadraticTo(w * 0.66f, h * 0.84f, w * 0.82f, h * 0.68f)
                        lineTo(w * 0.74f, h * 0.64f)
                        moveTo(w * 0.82f, h * 0.68f)
                        lineTo(w * 0.80f, h * 0.78f)
                    }
                    drawPath(path, tint, style = stroke)
                }
                8 -> {
                    // Dhanu (Sagittarius): Drawn Bow & Celestial Arrow
                    drawLine(tint, androidx.compose.ui.geometry.Offset(w * 0.24f, h * 0.76f), androidx.compose.ui.geometry.Offset(w * 0.78f, h * 0.22f), stroke.width, stroke.cap)
                    drawLine(tint, androidx.compose.ui.geometry.Offset(w * 0.54f, h * 0.22f), androidx.compose.ui.geometry.Offset(w * 0.78f, h * 0.22f), stroke.width, stroke.cap)
                    drawLine(tint, androidx.compose.ui.geometry.Offset(w * 0.78f, h * 0.22f), androidx.compose.ui.geometry.Offset(w * 0.78f, h * 0.46f), stroke.width, stroke.cap)
                    val bow = androidx.compose.ui.graphics.Path().apply {
                        moveTo(w * 0.24f, h * 0.46f)
                        quadraticTo(w * 0.44f, h * 0.56f, w * 0.54f, h * 0.76f)
                    }
                    drawPath(bow, tint, style = stroke)
                }
                9 -> {
                    // Makara (Capricorn): Sea-Goat V-Horn & Curled Tail
                    val path = androidx.compose.ui.graphics.Path().apply {
                        moveTo(w * 0.20f, h * 0.26f)
                        lineTo(w * 0.38f, h * 0.68f)
                        lineTo(w * 0.56f, h * 0.30f)
                        cubicTo(w * 0.74f, h * 0.24f, w * 0.82f, h * 0.52f, w * 0.62f, h * 0.64f)
                        cubicTo(w * 0.50f, h * 0.72f, w * 0.66f, h * 0.86f, w * 0.82f, h * 0.74f)
                    }
                    drawPath(path, tint, style = stroke)
                }
                10 -> {
                    // Kumbha (Aquarius): Twin Water-Bearer Waves
                    for (row in 0..1) {
                        val yOff = if (row == 0) h * 0.38f else h * 0.64f
                        val wave = androidx.compose.ui.graphics.Path().apply {
                            moveTo(w * 0.18f, yOff)
                            lineTo(w * 0.34f, yOff - 5.dp.toPx())
                            lineTo(w * 0.50f, yOff + 3.dp.toPx())
                            lineTo(w * 0.66f, yOff - 5.dp.toPx())
                            lineTo(w * 0.82f, yOff)
                        }
                        drawPath(wave, tint, style = stroke)
                    }
                }
                else -> {
                    // Meena (Pisces): Twin Opposing Fishes + Cosmic Bridge
                    val path = androidx.compose.ui.graphics.Path().apply {
                        moveTo(w * 0.24f, h * 0.20f)
                        quadraticTo(w * 0.44f, h * 0.50f, w * 0.24f, h * 0.80f)
                        moveTo(w * 0.76f, h * 0.20f)
                        quadraticTo(w * 0.56f, h * 0.50f, w * 0.76f, h * 0.80f)
                        moveTo(w * 0.22f, cy)
                        lineTo(w * 0.78f, cy)
                    }
                    drawPath(path, tint, style = stroke)
                    drawCircle(tint, radius = 1.4.dp.toPx(), center = androidx.compose.ui.geometry.Offset(w * 0.26f, h * 0.30f))
                    drawCircle(tint, radius = 1.4.dp.toPx(), center = androidx.compose.ui.geometry.Offset(w * 0.74f, h * 0.70f))
                }
            }
        }
    }
}

@Composable
fun DailyRashiBhavishyaCard(
    date: LocalDate,
    kannadaMode: Boolean,
    selectedRashiIndex: Int = 0,
    onSelectRashi: (Int) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val safeIdx = selectedRashiIndex.coerceIn(0, DailyRashiRepository.allRashis.lastIndex)
    val activeRashi = DailyRashiRepository.allRashis[safeIdx]

    var refreshNonce by remember { mutableStateOf(0) }
    var liveState by remember(safeIdx, date) {
        mutableStateOf(DailyRashiRepository.getCachedOrFallback(context, safeIdx, date))
    }

    LaunchedEffect(safeIdx, date, refreshNonce) {
        liveState = DailyRashiRepository.fetchLiveRashi(
            context = context,
            rashiIndex = safeIdx,
            date = date,
            forceRefresh = refreshNonce > 0
        )
    }

    val isRashiSpeaking = HolidayTtsManager.isSpeakingState && HolidayTtsManager.activeSourceState == "daily_rashi"
    val isRashiPaused = HolidayTtsManager.isPausedState && HolidayTtsManager.activeSourceState == "daily_rashi"

    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = modifier
            .fillMaxWidth()
            .border(
                width = 1.dp,
                color = activeRashi.accentColor.copy(alpha = 0.36f),
                shape = RoundedCornerShape(20.dp)
            )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Top Row: Animated Custom Rashi Emblem + Bilingual Title + LIVE Pill + TTS & Refresh
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f).padding(end = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Surface(
                        shape = CircleShape,
                        color = activeRashi.accentColor.copy(alpha = 0.16f),
                        modifier = Modifier.size(42.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            RashiVectorSymbol(
                                rashiIndex = activeRashi.index,
                                tint = activeRashi.accentColor,
                                animated = true,
                                modifier = Modifier.size(26.dp)
                            )
                        }
                    }

                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = if (kannadaMode) {
                                    "${activeRashi.nameKn} ರಾಶಿ ಭವಿಷ್ಯ"
                                } else {
                                    "${activeRashi.nameEn} • ${activeRashi.subtitleEn}"
                                },
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )

                            if (liveState.isLive) {
                                Surface(
                                    shape = CircleShape,
                                    color = Color(0xFF4CAF50).copy(alpha = 0.22f)
                                ) {
                                    Text(
                                        text = "LIVE",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = Color(0xFF2E7D32),
                                        maxLines = 1,
                                        softWrap = false,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }
                        }
                        Text(
                            text = if (kannadaMode) {
                                "${activeRashi.nameEn} (${activeRashi.elementKn}) • ${liveState.sourceLabel}"
                            } else {
                                "${activeRashi.nameKn} (${activeRashi.elementEn}) • ${liveState.sourceLabel}"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = activeRashi.accentColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    AnimatedVisibility(
                        visible = isRashiSpeaking || isRashiPaused,
                        enter = fadeIn(tween(160)) + scaleIn(tween(160), initialScale = 0.75f),
                        exit = fadeOut(tween(140)) + scaleOut(tween(140), targetScale = 0.75f)
                    ) {
                        Surface(
                            onClick = {
                                if (isRashiSpeaking) HolidayTtsManager.pause()
                                else HolidayTtsManager.resume(context)
                            },
                            shape = CircleShape,
                            color = activeRashi.accentColor,
                            modifier = Modifier.size(30.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = if (isRashiSpeaking) Icons.Default.Pause else Icons.Default.PlayArrow,
                                    contentDescription = "Pause or resume Rashi",
                                    tint = Color.White,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }

                    Surface(
                        onClick = {
                            val speech = HolidayInfo(
                                title = if (kannadaMode) "${activeRashi.nameKn} ರಾಶಿ ಭವಿಷ್ಯ" else "${activeRashi.nameEn} Daily Rashi",
                                type = if (kannadaMode) "ದೈನಂದಿನ ಭವಿಷ್ಯ" else activeRashi.subtitleEn,
                                importance = if (kannadaMode) liveState.forecastKn else liveState.forecastEn,
                                tradition = "",
                                symbol = HolidaySymbol.NEW_YEAR_SPARK
                            )
                            HolidayTtsManager.speakNextRandomVoice(
                                context = context,
                                holiday = speech,
                                includeDescription = true,
                                kannadaMode = kannadaMode,
                                sourceId = "daily_rashi"
                            )
                        },
                        shape = CircleShape,
                        color = activeRashi.accentColor.copy(alpha = 0.14f),
                        modifier = Modifier.size(30.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Default.VolumeUp,
                                contentDescription = "Read Rashi aloud",
                                tint = activeRashi.accentColor,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }

                    Surface(
                        onClick = { refreshNonce++ },
                        shape = CircleShape,
                        color = activeRashi.accentColor.copy(alpha = 0.14f),
                        modifier = Modifier.size(30.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = "Refresh live Rashi forecast",
                                tint = activeRashi.accentColor,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }

            // Middle Row: Scrollable 12-Rashi Selector with Individual Animated Celestial Emblems
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                DailyRashiRepository.allRashis.forEach { item ->
                    val isSelected = item.index == activeRashi.index
                    Surface(
                        onClick = { onSelectRashi(item.index) },
                        shape = RoundedCornerShape(12.dp),
                        color = if (isSelected) {
                            item.accentColor.copy(alpha = 0.18f)
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHigh
                        },
                        modifier = Modifier.border(
                            width = if (isSelected) 1.2.dp else 0.dp,
                            color = if (isSelected) item.accentColor else Color.Transparent,
                            shape = RoundedCornerShape(12.dp)
                        )
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            RashiVectorSymbol(
                                rashiIndex = item.index,
                                tint = if (isSelected) item.accentColor else MaterialTheme.colorScheme.onSurfaceVariant,
                                animated = isSelected,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = if (kannadaMode) item.nameKn else item.nameEn,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                color = if (isSelected) item.accentColor else MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }
            }

            // Prediction Container: Full unclipped daily forecast text
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = if (kannadaMode) liveState.forecastKn else liveState.forecastEn,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        lineHeight = androidx.compose.ui.unit.TextUnit(22f, androidx.compose.ui.unit.TextUnitType.Sp)
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                )
            }

            // Bottom Row: Lucky Color + Lucky Number Pills (zero truncation)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = activeRashi.accentColor.copy(alpha = 0.12f),
                    modifier = Modifier.weight(1.4f)
                ) {
                    Text(
                        text = if (kannadaMode) {
                            "ಶುಭ ಬಣ್ಣ: ${liveState.luckyColorKn}"
                        } else {
                            "Lucky Color: ${liveState.luckyColorEn}"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = activeRashi.accentColor,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }

                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = if (kannadaMode) {
                            "ಸಂಖ್ಯೆ: ${KannadaCalendarHelper.toKannadaDigits(liveState.luckyNumber)}"
                        } else {
                            "Lucky No: ${liveState.luckyNumber}"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Clip,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 6.dp)
                    )
                }
            }
        }
    }
}

object HolidayTtsManager {
    private var engine: TextToSpeech? = null
    @Volatile private var isReady = false
    private var cachedVoices: List<android.speech.tts.Voice> = emptyList()
    private var lastAppliedVoiceName: String? = null
    private var lastProfileIndex = -1
    private var currentSessionToken = 0L

    // Stored queue state so Pause -> Resume continues from the exact clause & voice
    private var pendingChunks: List<String> = emptyList()
    private var currentChunkIndex: Int = 0
    private var activeSourceId: String? = null
    private var activeKannadaMode: Boolean = false

    var isSpeakingState by mutableStateOf(false)
        private set
    var isPausedState by mutableStateOf(false)
        private set
    var activeSourceState by mutableStateOf<String?>(null)
        private set
    var activeProfileState by mutableStateOf<HolidayVoiceProfile?>(null)
        private set

    fun warmUp(context: Context) {
        if (engine != null) return
        val appCtx = context.applicationContext
        var ttsInstance: TextToSpeech? = null
        ttsInstance = TextToSpeech(appCtx) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val t = ttsInstance ?: return@TextToSpeech
                t.language = Locale.getDefault()
                cachedVoices = runCatching {
                    t.voices
                        ?.filter { !it.isNetworkConnectionRequired && it.locale.language == Locale.getDefault().language }
                        ?.sortedBy { it.name }
                        .orEmpty()
                }.getOrDefault(emptyList())
                isReady = true
                t.playSilentUtterance(10L, TextToSpeech.QUEUE_FLUSH, "warmup_prime")
            }
        }
        ttsInstance.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {
                if (utteranceId?.startsWith("tts_chunk_") == true) {
                    val parts = utteranceId.split("_")
                    val token = parts.getOrNull(2)?.toLongOrNull()
                    val idx = parts.getOrNull(3)?.toIntOrNull()
                    if (token == currentSessionToken && idx != null) {
                        currentChunkIndex = idx
                        isSpeakingState = true
                        isPausedState = false
                    }
                }
            }

            override fun onDone(utteranceId: String?) {
                if (utteranceId?.startsWith("tts_chunk_") == true) {
                    val parts = utteranceId.split("_")
                    val token = parts.getOrNull(2)?.toLongOrNull()
                    val idx = parts.getOrNull(3)?.toIntOrNull()
                    if (token == currentSessionToken && idx != null && idx >= pendingChunks.lastIndex && !isPausedState) {
                        isSpeakingState = false
                        isPausedState = false
                        activeSourceState = null
                        currentChunkIndex = 0
                    }
                }
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                if (!isPausedState) {
                    isSpeakingState = false
                    activeSourceState = null
                }
            }
        })
        engine = ttsInstance
    }

    private fun buildChunks(holiday: HolidayInfo, includeDescription: Boolean, kannadaMode: Boolean): List<String> {
        val localized = if (kannadaMode) KannadaCalendarHelper.localizeHoliday(holiday) else null
        return if (localized != null) {
            if (includeDescription) {
                listOf(localized.title, localized.type, localized.importance, localized.tradition)
            } else {
                listOf(localized.title, localized.type)
            }
        } else {
            if (includeDescription) {
                listOf("${holiday.title}.", "${holiday.type}.", holiday.importance, holiday.tradition)
            } else {
                listOf("${holiday.title}.", "${holiday.type}.")
            }
        }
    }

    private fun applyVoiceProfile(t: TextToSpeech, profileIndex: Int, kannadaMode: Boolean) {
        val chosen = TWENTY_HOLIDAY_VOICES[profileIndex]
        activeProfileState = chosen

        val targetLocale = if (kannadaMode) Locale("kn", "IN") else Locale.getDefault()
        if (t.isLanguageAvailable(targetLocale) >= TextToSpeech.LANG_AVAILABLE) {
            t.language = targetLocale
        } else {
            t.language = Locale.getDefault()
        }

        if (cachedVoices.isNotEmpty()) {
            val targetVoice = cachedVoices[profileIndex % cachedVoices.size]
            if (targetVoice.name != lastAppliedVoiceName) {
                runCatching {
                    t.voice = targetVoice
                    lastAppliedVoiceName = targetVoice.name
                }
            }
        }
        t.setPitch(chosen.pitch)
        t.setSpeechRate(chosen.speechRate)
    }

    private fun enqueueFromIndex(t: TextToSpeech, startIdx: Int) {
        if (pendingChunks.isEmpty() || startIdx !in pendingChunks.indices) {
            stop()
            return
        }
        val token = System.nanoTime()
        currentSessionToken = token
        isSpeakingState = true
        isPausedState = false

        for (i in startIdx until pendingChunks.size) {
            val mode = if (i == startIdx) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
            t.speak(pendingChunks[i], mode, null, "tts_chunk_${token}_$i")
        }
    }

    fun speakNextRandomVoice(
        context: Context,
        holiday: HolidayInfo,
        includeDescription: Boolean,
        kannadaMode: Boolean = false,
        sourceId: String = "holiday"
    ) {
        if (engine == null) warmUp(context)
        val t = engine ?: return

        var idx = TWENTY_HOLIDAY_VOICES.indices.random()
        if (idx == lastProfileIndex) {
            idx = (idx + 1) % TWENTY_HOLIDAY_VOICES.size
        }
        lastProfileIndex = idx

        currentSessionToken = 0L
        t.stop()

        if (!isReady) return

        activeSourceId = sourceId
        activeSourceState = sourceId
        activeKannadaMode = kannadaMode
        pendingChunks = buildChunks(holiday, includeDescription, kannadaMode)
        currentChunkIndex = 0

        applyVoiceProfile(t, idx, kannadaMode)
        enqueueFromIndex(t, 0)
    }

    fun pause() {
        val t = engine ?: return
        if (isSpeakingState && !isPausedState) {
            // Invalidate current token before t.stop() so onDone/onError don't clear paused state
            currentSessionToken = 0L
            t.stop()
            isSpeakingState = false
            isPausedState = true
        }
    }

    fun resume(context: Context) {
        if (engine == null) warmUp(context)
        val t = engine ?: return
        if (isPausedState && pendingChunks.isNotEmpty() && isReady) {
            val profileIdx = lastProfileIndex.coerceIn(0, TWENTY_HOLIDAY_VOICES.lastIndex)
            applyVoiceProfile(t, profileIdx, activeKannadaMode)
            enqueueFromIndex(t, currentChunkIndex.coerceIn(0, pendingChunks.lastIndex))
        }
    }

    fun stop() {
        currentSessionToken = 0L
        engine?.stop()
        isSpeakingState = false
        isPausedState = false
        activeSourceState = null
        activeSourceId = null
        pendingChunks = emptyList()
        currentChunkIndex = 0
    }
}

@Composable
fun HolidaySymbolCard(
    holiday: HolidayInfo,
    showDescription: Boolean,
    kannadaMode: Boolean = false,
    onToggleDescription: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val darkTheme = isSystemInDarkTheme()
    val isSpeaking = HolidayTtsManager.isSpeakingState && HolidayTtsManager.activeSourceState == "holiday"
    val isPaused = HolidayTtsManager.isPausedState && HolidayTtsManager.activeSourceState == "holiday"
    val activeVoiceProfile = HolidayTtsManager.activeProfileState

    LaunchedEffect(Unit) {
        HolidayTtsManager.warmUp(context)
    }

    val adaptiveAccent = remember(holiday.symbol, darkTheme) {
        if (!darkTheme) holiday.symbol.accentColor
        else when (holiday.symbol) {
            HolidaySymbol.CHRISTMAS_STAR -> Color(0xFFFF8A80)
            HolidaySymbol.PATRIOTIC_FLAG -> Color(0xFFFFAB40)
            HolidaySymbol.WHEAT_HARVEST -> Color(0xFF81C784)
            HolidaySymbol.HERITAGE_EMBLEM -> Color(0xFFCE93D8)
            HolidaySymbol.FESTIVE_DIYA -> Color(0xFFFFB74D)
            HolidaySymbol.NEW_YEAR_SPARK -> Color(0xFF80DEEA)
        }
    }

    // Stop speech automatically when switching dates
    LaunchedEffect(holiday) {
        if (HolidayTtsManager.isSpeakingState || HolidayTtsManager.isPausedState) {
            HolidayTtsManager.stop()
        }
    }

    val eyeInteraction = remember { MutableInteractionSource() }
    val eyePressed by eyeInteraction.collectIsPressedAsState()
    val eyeScale by animateFloatAsState(
        targetValue = if (eyePressed) 0.78f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "EyeClickScale"
    )
    val eyeRotation by animateFloatAsState(
        targetValue = if (showDescription) 0f else 180f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "EyeFlipRotation"
    )

    val speakerInteraction = remember { MutableInteractionSource() }
    val speakerPressed by speakerInteraction.collectIsPressedAsState()
    val speakerScale by animateFloatAsState(
        targetValue = if (speakerPressed) 0.78f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "SpeakerClickScale"
    )

    val infiniteTransition = rememberInfiniteTransition(label = "HolidaySymbolAnim")

    val swayAngle by infiniteTransition.animateFloat(
        initialValue = -10f,
        targetValue = 10f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1300, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "Sway"
    )

    val pulseScale by infiniteTransition.animateFloat(
        initialValue = 0.92f,
        targetValue = 1.12f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1000, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "Pulse"
    )

    val spinAngle by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 7000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "Spin"
    )

    val ringAlpha by infiniteTransition.animateFloat(
        initialValue = 0.16f,
        targetValue = 0.34f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1100, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "RingAlpha"
    )

    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.tertiaryContainer
        ),
        modifier = modifier
            .fillMaxWidth()
            .animateContentSize(
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = Spring.StiffnessMediumLow
                )
            )
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(adaptiveAccent.copy(alpha = ringAlpha))
                    .border(1.dp, adaptiveAccent.copy(alpha = 0.4f), CircleShape)
            ) {
                Icon(
                    imageVector = holiday.symbol.icon,
                    contentDescription = holiday.title,
                    tint = adaptiveAccent,
                    modifier = Modifier
                        .size(24.dp)
                        .graphicsLayer {
                            when (holiday.symbol) {
                                HolidaySymbol.WHEAT_HARVEST,
                                HolidaySymbol.PATRIOTIC_FLAG -> {
                                    rotationZ = swayAngle
                                }
                                HolidaySymbol.FESTIVE_DIYA -> {
                                    scaleX = pulseScale
                                    scaleY = pulseScale
                                    translationY = (1f - pulseScale) * 8f
                                }
                                HolidaySymbol.CHRISTMAS_STAR -> {
                                    rotationZ = spinAngle
                                    scaleX = pulseScale
                                    scaleY = pulseScale
                                }
                                HolidaySymbol.HERITAGE_EMBLEM,
                                HolidaySymbol.NEW_YEAR_SPARK -> {
                                    scaleX = pulseScale
                                    scaleY = pulseScale
                                }
                            }
                        }
                )
            }

            Column(modifier = Modifier.weight(1f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 6.dp)
                    ) {
                        val localizedHoliday = remember(holiday, kannadaMode) {
                            if (kannadaMode) KannadaCalendarHelper.localizeHoliday(holiday) else null
                        }
                        Text(
                            text = localizedHoliday?.title ?: holiday.title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onTertiaryContainer
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = adaptiveAccent.copy(alpha = 0.18f)
                        ) {
                            Text(
                                text = localizedHoliday?.type ?: holiday.type,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = adaptiveAccent,
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                            )
                        }
                    }

                    // Action controls:
                    // 1) Speaker button: tap anytime to immediately switch to next random voice & speak
                    // 2) Stop button (appears while speaking)
                    // 3) Eye toggle button
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        // Pause / Play (Resume) button when Holiday TTS is active or paused
                        AnimatedVisibility(
                            visible = isSpeaking || isPaused,
                            enter = fadeIn(tween(160)) + scaleIn(tween(160), initialScale = 0.75f),
                            exit = fadeOut(tween(140)) + scaleOut(tween(140), targetScale = 0.75f)
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary)
                                    .clickable {
                                        if (isSpeaking) HolidayTtsManager.pause()
                                        else HolidayTtsManager.resume(context)
                                    }
                            ) {
                                Icon(
                                    imageVector = if (isSpeaking) Icons.Default.Pause else Icons.Default.PlayArrow,
                                    contentDescription = if (isSpeaking) "Pause reading" else "Resume reading",
                                    tint = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }

                        // Speaker button: Start reading or switch to next random voice
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(34.dp)
                                .graphicsLayer {
                                    scaleX = speakerScale
                                    scaleY = speakerScale
                                }
                                .clip(CircleShape)
                                .background(
                                    if (isSpeaking || isPaused) adaptiveAccent
                                    else adaptiveAccent.copy(alpha = 0.18f)
                                )
                                .clickable(
                                    interactionSource = speakerInteraction,
                                    indication = ripple(bounded = true),
                                    onClick = {
                                        HolidayTtsManager.speakNextRandomVoice(
                                            context = context,
                                            holiday = holiday,
                                            includeDescription = showDescription,
                                            kannadaMode = kannadaMode,
                                            sourceId = "holiday"
                                        )
                                    }
                                )
                        ) {
                            Icon(
                                imageVector = Icons.Default.VolumeUp,
                                contentDescription = if (isSpeaking || isPaused) "Switch random voice" else "Read holiday aloud",
                                tint = if (isSpeaking || isPaused) MaterialTheme.colorScheme.surface else adaptiveAccent,
                                modifier = Modifier
                                    .size(18.dp)
                                    .graphicsLayer {
                                        if (isSpeaking) {
                                            scaleX = pulseScale
                                            scaleY = pulseScale
                                        }
                                    }
                            )
                        }

                        AnimatedVisibility(
                            visible = isSpeaking || isPaused,
                            enter = fadeIn(tween(160)) + scaleIn(tween(160), initialScale = 0.75f),
                            exit = fadeOut(tween(140)) + scaleOut(tween(140), targetScale = 0.75f)
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.errorContainer)
                                    .clickable { HolidayTtsManager.stop() }
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Stop,
                                    contentDescription = "Stop reading",
                                    tint = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.size(17.dp)
                                )
                            }
                        }

                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(34.dp)
                                .graphicsLayer {
                                    scaleX = eyeScale
                                    scaleY = eyeScale
                                }
                                .clip(CircleShape)
                                .background(adaptiveAccent.copy(alpha = 0.18f))
                                .clickable(
                                    interactionSource = eyeInteraction,
                                    indication = ripple(bounded = true),
                                    onClick = onToggleDescription
                                )
                        ) {
                            Crossfade(
                                targetState = showDescription,
                                animationSpec = tween(durationMillis = 200),
                                label = "EyeIconCrossfade"
                            ) { visible ->
                                Icon(
                                    imageVector = if (visible) Icons.Default.Visibility else Icons.Default.VisibilityOff,
                                    contentDescription = if (visible) "Hide holiday description" else "Show holiday description",
                                    tint = adaptiveAccent,
                                    modifier = Modifier
                                        .size(18.dp)
                                        .graphicsLayer {
                                            rotationY = eyeRotation
                                        }
                                )
                            }
                        }
                    }
                }

                // Full unclipped voice badge row when speaking or paused
                AnimatedVisibility(
                    visible = (isSpeaking || isPaused) && activeVoiceProfile != null,
                    enter = fadeIn(tween(180)) + expandVertically(tween(180)),
                    exit = fadeOut(tween(140)) + shrinkVertically(tween(140))
                ) {
                    activeVoiceProfile?.let { voice ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.padding(top = 6.dp)
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = adaptiveAccent.copy(alpha = 0.18f)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                ) {
                                    Icon(
                                        imageVector = if (isPaused) Icons.Default.PauseCircle else Icons.Default.GraphicEq,
                                        contentDescription = null,
                                        tint = adaptiveAccent,
                                        modifier = Modifier.size(13.dp)
                                    )
                                    Text(
                                        text = if (isPaused) "Paused • Voice #${voice.id}/20 (${voice.name})"
                                        else "Voice #${voice.id}/20 • ${voice.name}",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Medium,
                                        color = adaptiveAccent,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                }

                if (showDescription) {
                    val localizedDesc = remember(holiday, kannadaMode) {
                        if (kannadaMode) KannadaCalendarHelper.localizeHoliday(holiday) else null
                    }
                    Column(
                        modifier = Modifier.padding(top = 8.dp)
                    ) {
                        Text(
                            text = localizedDesc?.importance ?: holiday.importance,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.94f)
                        )

                        Spacer(modifier = Modifier.height(6.dp))

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.AutoAwesome,
                                contentDescription = null,
                                tint = adaptiveAccent,
                                modifier = Modifier.size(13.dp)
                            )
                            Text(
                                text = localizedDesc?.tradition ?: holiday.tradition,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.88f)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun DayCell(
    date: LocalDate,
    isSelected: Boolean,
    isToday: Boolean,
    holiday: HolidayInfo?,
    dayEvents: List<CalendarEvent>,
    layerColors: Map<CalendarLayer, Color>,
    kannadaMode: Boolean = false,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isHoliday = holiday != null
    val isSunday = date.dayOfWeek == DayOfWeek.SUNDAY
    val darkTheme = isSystemInDarkTheme()
    val sundayRed = if (darkTheme) Color(0xFFFF4D4D) else Color(0xFFD50000)
    val holidayAccent = layerColors[CalendarLayer.HOLIDAYS] ?: Color(0xFF26A69A)

    // Sundays use a curved-edge box (12.dp rounded corners); other days keep CircleShape
    val cellShape = if (isSunday) RoundedCornerShape(12.dp) else CircleShape

    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()

    val cellScale by animateFloatAsState(
        targetValue = when {
            isPressed -> 0.80f
            isSelected -> 1.06f
            else -> 1f
        },
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioLowBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "DayCellScale"
    )

    val containerColor by animateColorAsState(
        targetValue = when {
            isSelected && isSunday -> sundayRed
            isSelected -> MaterialTheme.colorScheme.primary
            isSunday -> sundayRed.copy(alpha = if (darkTheme) 0.14f else 0.10f)
            isHoliday -> MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.65f)
            else -> Color.Transparent
        },
        animationSpec = tween(durationMillis = 220),
        label = "DayCellBg"
    )

    val haloScale = remember { Animatable(0.75f) }
    val haloAlpha = remember { Animatable(0f) }

    LaunchedEffect(isSelected) {
        if (isSelected) {
            haloScale.snapTo(0.8f)
            haloAlpha.snapTo(0.45f)
            launch {
                haloScale.animateTo(
                    targetValue = 1.35f,
                    animationSpec = tween(durationMillis = 420, easing = FastOutSlowInEasing)
                )
            }
            launch {
                haloAlpha.animateTo(
                    targetValue = 0f,
                    animationSpec = tween(durationMillis = 420, easing = LinearEasing)
                )
            }
        }
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .height(46.dp)
            .clip(cellShape)
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(bounded = false, radius = 23.dp),
                onClick = onClick
            )
    ) {
        if (haloAlpha.value > 0.01f) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .graphicsLayer {
                        scaleX = haloScale.value
                        scaleY = haloScale.value
                        alpha = haloAlpha.value
                    }
                    .clip(cellShape)
                    .background(if (isSunday) sundayRed else MaterialTheme.colorScheme.primary)
            )
        }

        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(40.dp)
                .graphicsLayer {
                    scaleX = cellScale
                    scaleY = cellScale
                }
                .clip(cellShape)
                .background(containerColor)
                .then(
                    when {
                        isToday && !isSelected -> Modifier.border(
                            1.5.dp,
                            if (isSunday) sundayRed else MaterialTheme.colorScheme.primary,
                            cellShape
                        )
                        isSunday && !isSelected -> Modifier.border(
                            1.dp,
                            sundayRed.copy(alpha = if (darkTheme) 0.45f else 0.35f),
                            cellShape
                        )
                        isHoliday && !isSelected -> Modifier.border(
                            1.dp,
                            holidayAccent.copy(alpha = 0.6f),
                            cellShape
                        )
                        else -> Modifier
                    }
                )
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = if (kannadaMode) KannadaCalendarHelper.toKannadaDigits(date.dayOfMonth) else date.dayOfMonth.toString(),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (isSelected || isToday || isHoliday || isSunday) FontWeight.Bold else FontWeight.Normal,
                    color = when {
                        isSelected && isSunday -> Color.White
                        isSelected -> MaterialTheme.colorScheme.onPrimary
                        isSunday -> sundayRed
                        isHoliday -> MaterialTheme.colorScheme.onTertiaryContainer
                        isToday -> MaterialTheme.colorScheme.primary
                        else -> MaterialTheme.colorScheme.onSurface
                    }
                )
                if (dayEvents.isNotEmpty() || isHoliday) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                        modifier = Modifier.padding(top = 1.dp)
                    ) {
                        if (isHoliday) {
                            Box(
                                modifier = Modifier
                                    .size(4.5.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (isSelected) MaterialTheme.colorScheme.onPrimary
                                        else holidayAccent
                                    )
                            )
                        }
                        dayEvents.take(if (isHoliday) 2 else 3).forEach { ev ->
                            val dotColor = layerColors[ev.layer] ?: ev.layer.defaultColor
                            Box(
                                modifier = Modifier
                                    .size(4.5.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (isSelected) MaterialTheme.colorScheme.onPrimary
                                        else dotColor
                                    )
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun EventCardItem(
    event: CalendarEvent,
    layerColor: Color,
    showDateBadge: Boolean,
    onToggleComplete: () -> Unit,
    onClick: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer
        ),
        modifier = modifier
            .fillMaxWidth()
            .alpha(if (event.isCompleted) 0.65f else 1f)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .width(6.dp)
                    .fillMaxHeight()
                    .background(layerColor)
            )

            IconButton(
                onClick = onToggleComplete,
                modifier = Modifier.size(40.dp)
            ) {
                Icon(
                    imageVector = if (event.isCompleted) Icons.Filled.CheckCircle else Icons.Outlined.Circle,
                    contentDescription = "Complete",
                    tint = if (event.isCompleted) layerColor
                    else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(vertical = 12.dp)
            ) {
                Text(
                    text = event.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    textDecoration = if (event.isCompleted) TextDecoration.LineThrough else TextDecoration.None,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (event.location.isNotBlank() || event.notes.isNotBlank()) {
                    Text(
                        text = listOf(event.location, event.notes)
                            .filter { it.isNotBlank() }
                            .joinToString(" • "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = event.layer.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = layerColor
                    )
                    if (showDateBadge) {
                        Text(
                            text = "• ${event.date.format(DateTimeFormatter.ofPattern("EEE, MMM d"))}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            Column(
                horizontalAlignment = Alignment.End,
                modifier = Modifier.padding(start = 6.dp)
            ) {
                Text(
                    text = event.startTime,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                if (event.endTime.isNotBlank()) {
                    Text(
                        text = event.endTime,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            IconButton(
                onClick = onDelete,
                modifier = Modifier.padding(end = 4.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.DeleteOutline,
                    contentDescription = "Delete Event",
                    tint = MaterialTheme.colorScheme.error
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EventEditorBottomSheet(
    initialEvent: CalendarEvent?,
    defaultDate: LocalDate,
    defaultDurationMinutes: Int,
    timeFeedbackEnabled: Boolean,
    layerColors: Map<CalendarLayer, Color>,
    onDismiss: () -> Unit,
    onDelete: (() -> Unit)? = null,
    onSave: (CalendarEvent) -> Unit
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()

    val defaultEndFormatted = remember(defaultDurationMinutes) {
        LocalTime.of(10, 0).plusMinutes(defaultDurationMinutes.toLong())
            .format(DateTimeFormatter.ofPattern("hh:mm a", Locale.US))
    }

    var title by remember { mutableStateOf(initialEvent?.title ?: "") }
    val date by remember { mutableStateOf(initialEvent?.date ?: defaultDate) }
    var startTime by remember { mutableStateOf(initialEvent?.startTime ?: "10:00 AM") }
    var endTime by remember { mutableStateOf(initialEvent?.endTime ?: defaultEndFormatted) }
    var location by remember { mutableStateOf(initialEvent?.location ?: "") }
    var notes by remember { mutableStateOf(initialEvent?.notes ?: "") }
    var layer by remember { mutableStateOf(initialEvent?.layer ?: CalendarLayer.MY_CALENDAR) }

    var showStartTimePicker by remember { mutableStateOf(false) }
    var showEndTimePicker by remember { mutableStateOf(false) }

    var contentEntered by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        contentEntered = true
    }

    fun smoothDismiss() {
        scope.launch {
            sheetState.hide()
        }.invokeOnCompletion {
            if (!sheetState.isVisible) {
                onDismiss()
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        dragHandle = { BottomSheetDefaults.DragHandle() }
    ) {
        AnimatedVisibility(
            visible = contentEntered,
            enter = fadeIn(tween(260, easing = FastOutSlowInEasing)) +
                slideInVertically(
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioNoBouncy,
                        stiffness = Spring.StiffnessMediumLow
                    ),
                    initialOffsetY = { it / 10 }
                )
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .imePadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = if (initialEvent == null) "Create Event" else "Edit Event",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = date.format(DateTimeFormatter.ofPattern("EEEE, MMM d, yyyy")),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    if (onDelete != null) {
                        TextButton(
                            onClick = onDelete,
                            colors = ButtonDefaults.textButtonColors(
                                contentColor = MaterialTheme.colorScheme.error
                            )
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.DeleteOutline,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Delete")
                        }
                    }
                }

                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Event Title") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CalendarLayer.entries.filter { it != CalendarLayer.HOLIDAYS }.forEach { itemLayer ->
                        val chipColor = layerColors[itemLayer] ?: itemLayer.defaultColor
                        FilterChip(
                            selected = layer == itemLayer,
                            onClick = { layer = itemLayer },
                            leadingIcon = {
                                Box(
                                    modifier = Modifier
                                        .size(10.dp)
                                        .clip(CircleShape)
                                        .background(chipColor)
                                )
                            },
                            label = { Text(itemLayer.label) }
                        )
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Timer:",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    listOf(15, 30, 45, 60, 90).forEach { mins ->
                        AssistChip(
                            onClick = {
                                TimeFeedback.playTimerSetFeedback(context, timeFeedbackEnabled)
                                val parsedStart = runCatching {
                                    LocalTime.parse(startTime, DateTimeFormatter.ofPattern("hh:mm a", Locale.US))
                                }.getOrElse { LocalTime.of(10, 0) }
                                endTime = parsedStart.plusMinutes(mins.toLong())
                                    .format(DateTimeFormatter.ofPattern("hh:mm a", Locale.US))
                            },
                            label = { Text("+${mins}m") }
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OutlinedButton(
                        onClick = { showStartTimePicker = true },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.Schedule, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Start: $startTime", maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = { showEndTimePicker = true },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.Schedule, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("End: ${endTime.ifBlank { "None" }}", maxLines = 1)
                    }
                }

                OutlinedTextField(
                    value = location,
                    onValueChange = { location = it },
                    label = { Text("Location (optional)") },
                    leadingIcon = { Icon(Icons.Default.Place, contentDescription = null) },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text("Notes (optional)") },
                    leadingIcon = { Icon(Icons.Default.Notes, contentDescription = null) },
                    maxLines = 3,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OutlinedButton(
                        onClick = { smoothDismiss() },
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp)
                    ) {
                        Text("Cancel")
                    }
                    Button(
                        onClick = {
                            if (title.isNotBlank()) {
                                val saved = CalendarEvent(
                                    id = initialEvent?.id ?: System.currentTimeMillis(),
                                    date = date,
                                    title = title.trim(),
                                    startTime = startTime,
                                    endTime = endTime,
                                    location = location.trim(),
                                    notes = notes.trim(),
                                    layer = layer,
                                    isCompleted = initialEvent?.isCompleted ?: false,
                                    isFromGmail = initialEvent?.isFromGmail ?: false
                                )
                                scope.launch {
                                    sheetState.hide()
                                }.invokeOnCompletion {
                                    onSave(saved)
                                }
                            }
                        },
                        enabled = title.isNotBlank(),
                        modifier = Modifier
                            .weight(1.4f)
                            .height(50.dp)
                    ) {
                        Text(if (initialEvent == null) "Save Event" else "Update Event")
                    }
                }
            }
        }
    }

    if (showStartTimePicker) {
        Md3TimePickerDialog(
            initialTimeStr = startTime,
            feedbackEnabled = timeFeedbackEnabled,
            onDismiss = { showStartTimePicker = false },
            onConfirm = { formatted ->
                startTime = formatted
                showStartTimePicker = false
            }
        )
    }

    if (showEndTimePicker) {
        Md3TimePickerDialog(
            initialTimeStr = endTime,
            feedbackEnabled = timeFeedbackEnabled,
            onDismiss = { showEndTimePicker = false },
            onConfirm = { formatted ->
                endTime = formatted
                showEndTimePicker = false
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Md3TimePickerDialog(
    initialTimeStr: String,
    feedbackEnabled: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    val context = LocalContext.current

    val initialLocalTime = remember(initialTimeStr) {
        runCatching {
            LocalTime.parse(initialTimeStr, DateTimeFormatter.ofPattern("hh:mm a", Locale.US))
        }.getOrElse { LocalTime.of(10, 0) }
    }

    val state = rememberTimePickerState(
        initialHour = initialLocalTime.hour,
        initialMinute = initialLocalTime.minute,
        is24Hour = false
    )

    var isFirstComposition by remember { mutableStateOf(true) }
    LaunchedEffect(state.hour, state.minute) {
        if (isFirstComposition) {
            isFirstComposition = false
        } else {
            TimeFeedback.playTimeDialFeedback(context, feedbackEnabled)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = {
                TimeFeedback.playTimerSetFeedback(context, feedbackEnabled)
                val time = LocalTime.of(state.hour, state.minute)
                onConfirm(time.format(DateTimeFormatter.ofPattern("hh:mm a", Locale.US)))
            }) { Text("OK") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
        text = {
            TimePicker(state = state)
        }
    )
}
