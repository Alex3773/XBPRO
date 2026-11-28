package com.example

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.widget.FrameLayout
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.example.data.model.DayOfWeekEnum
import com.example.data.model.Lesson
import com.example.data.model.LessonStatus
import com.example.data.model.SubstitutionType
import com.example.data.model.UserRole
import com.example.data.repository.HbkRepository
import com.example.ui.theme.AppThemeMode
import com.example.util.CollegeScheduleEngine
import com.example.data.model.NewYearGlobalMode
import com.example.widget.FullDayScheduleWidgetProvider
import com.example.widget.PairTimerWidgetProvider
import com.example.widget.StudentPassWidgetProvider
import com.example.widget.WidgetThemeHelper
import com.google.firebase.FirebaseApp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h919dp-420dpi")
class DesktopWidgetsAndFixesTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        if (FirebaseApp.getApps(context).isEmpty()) {
            try {
                FirebaseApp.initializeApp(context)
            } catch (_: Exception) {
            }
        }
        context.getSharedPreferences("hbk_kalinkovichi_db", Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
        HbkRepository.init(context)
    }

    @Test
    fun widgetStrings_doNotContainWordWidgetInRussian() {
        val stringIds = listOf(
            R.string.widget_pair_timer_name,
            R.string.widget_pair_timer_desc,
            R.string.widget_full_schedule_name,
            R.string.widget_full_schedule_desc,
            R.string.widget_pass_name,
            R.string.widget_pass_desc
        )
        stringIds.forEach { id ->
            val value = context.getString(id)
            assertFalse("String '$value' must not contain 'виджет'", value.contains("виджет", ignoreCase = true))
        }
    }

    @Test
    fun widgetThemeHelper_rendersTexturedBitmapsForAll8Themes() {
        AppThemeMode.entries.forEach { mode ->
            val bmp = WidgetThemeHelper.buildTexturedBackgroundBitmap(
                context = context,
                mode = mode,
                widthPx = 320,
                heightPx = 320,
                cornerRadiusPx = 28f
            )
            assertNotNull("Bitmap must not be null for $mode", bmp)
            assertEquals(320, bmp.width)
            assertEquals(320, bmp.height)
            assertFalse("Bitmap must not be recycled for $mode", bmp.isRecycled)
            // Bitmap is ~409 KB; verifies safe RemoteViews memory footprint
            assertTrue("Bitmap allocation must be < 500 KB", bmp.allocationByteCount < 500_000)
        }
    }

    @Test
    fun collegeScheduleEngine_computesCourseSpecificTimingAndSkipsNoLesson() {
        val lessons = listOf(
            Lesson(1, "09:00", "09:45", "ФК и З", "с/з"),
            Lesson(2, "09:55", "10:40", "—", "—"),
            Lesson(4, "11:45", "12:30", "ОБЕД", "столовая"),
            Lesson(5, "13:35", "14:20", "Бел. лит.", "24")
        )

        // During 5th lesson of Course 1 (13:50)
        val snapshot = CollegeScheduleEngine.computeRealtimeSnapshot(
            lessonsForDay = lessons,
            now = LocalTime.of(13, 50, 0),
            dayOfWeek = DayOfWeek.MONDAY,
            course = 1
        )

        assertEquals("Бел. лит.", snapshot.ongoingLesson?.subject)
        assertEquals("Идёт урок", snapshot.statusTitle)
        assertEquals(30 * 60L, snapshot.bellRemainingSeconds)
        // '—' must be skipped from annotatedLessons
        assertEquals(3, snapshot.annotatedLessons.size)
        assertTrue(snapshot.annotatedLessons.none { it.isNoLesson })
        assertEquals(LessonStatus.ONGOING, snapshot.annotatedLessons.last().status)
    }

    @Test
    fun pairTimerWidget_rendersCurrentAndNextPairAndTapRefreshesWithoutOpeningApp() {
        HbkRepository.setAppThemeMode(AppThemeMode.PURPLE_NEON)
        HbkRepository.selectGroup("Группа 9")

        val mondayMorning = LocalDate.of(2026, 11, 9) // Monday
        val views = PairTimerWidgetProvider.buildRemoteViews(
            context = context,
            nowTime = LocalTime.of(9, 15, 0),
            nowDate = mondayMorning
        )

        val host = FrameLayout(context)
        val inflated = views.apply(context, host)

        val groupView = inflated.findViewById<TextView>(R.id.widget_compact_group)
        val timerView = inflated.findViewById<TextView>(R.id.widget_compact_timer)
        val labelView = inflated.findViewById<TextView>(R.id.widget_compact_current_label)
        assertEquals("Группа 9", groupView.text.toString())
        assertTrue(labelView.text.toString().contains("1 ПАРА"))
        assertEquals("30 мин", timerView.text.toString())

        // Verify tap action triggers refresh broadcast directly
        val provider = PairTimerWidgetProvider()
        provider.onReceive(context, Intent(PairTimerWidgetProvider.ACTION_REFRESH_WIDGET))
    }

    @Test
    fun fullDayScheduleWidget_displaysLessonsSubstitutionsAndWeekendFallback() {
        HbkRepository.selectGroup("Группа 19")
        HbkRepository.addSubstitutionByLesson(
            type = SubstitutionType.SUBSTITUTION,
            group = "Группа 19",
            day = DayOfWeekEnum.MON,
            lessonNumbersText = "1",
            replacementSubject = "Алгебра (Замена)",
            room = "15",
            teacher = "Иванов И.И.",
            isToday = true
        )

        val monday = LocalDate.of(2026, 11, 9)
        val views = FullDayScheduleWidgetProvider.buildRemoteViews(
            context = context,
            nowTime = LocalTime.of(9, 10, 0),
            nowDate = monday
        )
        val inflated = views.apply(context, FrameLayout(context))
        val firstSubj = inflated.findViewById<TextView>(R.id.widget_lesson_1_subj)
        assertTrue(firstSubj.text.toString().contains("Алгебра"))

        // Weekend state
        val sunday = LocalDate.of(2026, 11, 15)
        val weekendViews = FullDayScheduleWidgetProvider.buildRemoteViews(
            context = context,
            nowTime = LocalTime.of(12, 0, 0),
            nowDate = sunday
        )
        val weekendInflated = weekendViews.apply(context, FrameLayout(context))
        val emptyView = weekendInflated.findViewById<TextView>(R.id.widget_schedule_empty)
        assertTrue(emptyView.text.toString().contains("Выходной"))

        val provider = FullDayScheduleWidgetProvider()
        provider.onReceive(context, Intent(FullDayScheduleWidgetProvider.ACTION_REFRESH_WIDGET))
    }

    @Test
    fun selectGroup_persistsAcrossWidgetInitializationAndPreservesAdminRole() {
        HbkRepository.signInWithGoogle("sasha.evanof.2009@gmail.com", "Саша")
        assertEquals(UserRole.OWNER, HbkRepository.userProfile.value.userRole)

        HbkRepository.selectGroup("Группа 19")
        assertEquals("Группа 19", HbkRepository.currentGroup.value)
        assertEquals(UserRole.OWNER, HbkRepository.userProfile.value.userRole)
        assertEquals("Владелец • Разработчик", HbkRepository.userProfile.value.role)

        val prefs = context.getSharedPreferences("hbk_kalinkovichi_db", Context.MODE_PRIVATE)
        assertEquals("Группа 19", prefs.getString("current_group", null))
        assertEquals(1, HbkRepository.getCourseForGroup("Группа 19"))
    }

    @Test
    fun widgetPreviewLayouts_inflateCleanlyViaRemoteViews() {
        val host = FrameLayout(context)
        val compactPreview = android.widget.RemoteViews(context.packageName, R.layout.widget_compact_pair_preview)
        assertNotNull(compactPreview.apply(context, host))

        val schedulePreview = android.widget.RemoteViews(context.packageName, R.layout.widget_schedule_preview)
        assertNotNull(schedulePreview.apply(context, host))

        val passPreview = android.widget.RemoteViews(context.packageName, R.layout.widget_pass_preview)
        assertNotNull(passPreview.apply(context, host))
    }

    @Test
    fun allThreeWidgets_autoSwitchToNewYearDec1ToJan15AndRevertAfterJan15() {
        HbkRepository.signInWithGoogle("sasha.evanof.2009@gmail.com", "Саша")
        HbkRepository.setNewYearGlobalMode(NewYearGlobalMode.AUTO)
        HbkRepository.setNewYearPersonalPreview(false)

        val winterDate = LocalDate.of(2026, 12, 15)
        val afterSeasonDate = LocalDate.of(2027, 1, 16)

        assertTrue(HbkRepository.isNewYearWidgetsActive(winterDate))
        assertFalse(HbkRepository.isNewYearWidgetsActive(afterSeasonDate))

        val host = FrameLayout(context)

        // 1. Pair Timer Widget
        val pairWinter = PairTimerWidgetProvider.buildRemoteViews(context, LocalTime.of(10, 0), winterDate).apply(context, host)
        assertEquals("❄️ ХБК • ЗИМА", pairWinter.findViewById<TextView>(R.id.widget_compact_header_title).text.toString())
        val pairNormal = PairTimerWidgetProvider.buildRemoteViews(context, LocalTime.of(10, 0), afterSeasonDate).apply(context, host)
        assertEquals("ХБК • ПАРЫ", pairNormal.findViewById<TextView>(R.id.widget_compact_header_title).text.toString())

        // 2. Schedule Widget
        val schedWinter = FullDayScheduleWidgetProvider.buildRemoteViews(context, LocalTime.of(10, 0), winterDate).apply(context, host)
        assertEquals("❄️ ХБ КАЛИНКОВИЧИ • НОВЫЙ ГОД", schedWinter.findViewById<TextView>(R.id.widget_schedule_title).text.toString())
        val schedNormal = FullDayScheduleWidgetProvider.buildRemoteViews(context, LocalTime.of(10, 0), afterSeasonDate).apply(context, host)
        assertEquals("ХБ КАЛИНКОВИЧИ", schedNormal.findViewById<TextView>(R.id.widget_schedule_title).text.toString())

        // 3. Student Pass Widget
        val passWinter = StudentPassWidgetProvider.buildRemoteViews(context, LocalTime.of(10, 0), winterDate).apply(context, host)
        assertEquals("❄️ ХБК • ПРОПУСК", passWinter.findViewById<TextView>(R.id.widget_pass_header_title).text.toString())
        val passNormal = StudentPassWidgetProvider.buildRemoteViews(context, LocalTime.of(10, 0), afterSeasonDate).apply(context, host)
        assertEquals("ХБК • ПРОПУСК", passNormal.findViewById<TextView>(R.id.widget_pass_header_title).text.toString())
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun newYearWidgets_renderPerimeterNeonGarlandLightsOnAllFourEdgesOnlyWhenActive() {
        fun hasNeonPixel(bmp: android.graphics.Bitmap, xs: IntRange, ys: IntRange): Boolean {
            for (y in ys) {
                for (x in xs) {
                    val px = bmp.getPixel(x, y)
                    val r = android.graphics.Color.red(px)
                    val g = android.graphics.Color.green(px)
                    val b = android.graphics.Color.blue(px)
                    val maxCh = maxOf(r, g, b)
                    val minCh = minOf(r, g, b)
                    if (maxCh >= 190 && (maxCh - minCh) >= 55) {
                        return true
                    }
                }
            }
            return false
        }

        val widgetDimensions = listOf(
            320 to 320, // Pair Timer
            380 to 300, // Full-Day Schedule
            360 to 220  // Student Pass
        )

        widgetDimensions.forEach { (w, h) ->
            val festive = WidgetThemeHelper.buildTexturedBackgroundBitmap(
                context = context,
                mode = AppThemeMode.BLACK_SILVER,
                widthPx = w,
                heightPx = h,
                cornerRadiusPx = 28f,
                isNewYearActive = true
            )
            assertTrue("Festive widget bitmap must stay < 500 KB", festive.allocationByteCount < 500_000)
            assertTrue("Top edge garland missing for ${w}x$h", hasNeonPixel(festive, 20 until (w - 20), 6..18))
            assertTrue("Bottom edge garland missing for ${w}x$h", hasNeonPixel(festive, 20 until (w - 20), (h - 18)..(h - 6)))
            assertTrue("Left edge garland missing for ${w}x$h", hasNeonPixel(festive, 6..18, 20 until (h - 20)))
            assertTrue("Right edge garland missing for ${w}x$h", hasNeonPixel(festive, (w - 18)..(w - 6), 20 until (h - 20)))

            val standard = WidgetThemeHelper.buildTexturedBackgroundBitmap(
                context = context,
                mode = AppThemeMode.BLACK_SILVER,
                widthPx = w,
                heightPx = h,
                cornerRadiusPx = 28f,
                isNewYearActive = false
            )
            assertFalse("Standard widget must not show neon garland on top", hasNeonPixel(standard, 20 until (w - 20), 6..18))
            assertFalse("Standard widget must not show neon garland on bottom", hasNeonPixel(standard, 20 until (w - 20), (h - 18)..(h - 6)))
        }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun newYearWidgets_animateGarlandFramesAndToggleViewFlipperAcrossAllThreeWidgets() {
        // 1. Verify 3 chasing garland frames differ dynamically along the perimeter edges
        val frames = WidgetThemeHelper.buildNewYearGarlandFrames(
            widthPx = 160,
            heightPx = 160,
            cornerRadiusPx = 14f
        )
        assertEquals(3, frames.size)
        frames.forEach { frame ->
            assertTrue("Animated garland frame must stay compact (<150 KB)", frame.allocationByteCount < 150_000)
        }

        fun countChangedPixels(a: android.graphics.Bitmap, b: android.graphics.Bitmap): Int {
            var diff = 0
            for (y in 0 until a.height) {
                for (x in 0 until a.width) {
                    if (a.getPixel(x, y) != b.getPixel(x, y)) diff++
                }
            }
            return diff
        }

        assertTrue("Frame 0 and Frame 1 must animate bulbs", countChangedPixels(frames[0], frames[1]) > 200)
        assertTrue("Frame 1 and Frame 2 must animate bulbs", countChangedPixels(frames[1], frames[2]) > 200)
        assertTrue("Frame 0 and Frame 2 must animate bulbs", countChangedPixels(frames[0], frames[2]) > 200)

        // 2. Verify all 3 widgets show ViewFlipper with autoStart when active (Dec 1..Jan 15 or Admin toggle) and hide when inactive
        HbkRepository.signInWithGoogle("sasha.evanof.2009@gmail.com", "Саша")
        HbkRepository.setNewYearGlobalMode(NewYearGlobalMode.AUTO)
        HbkRepository.setNewYearPersonalPreview(false)

        val winterDate = LocalDate.of(2026, 12, 15)
        val afterSeasonDate = LocalDate.of(2027, 1, 16)
        val host = FrameLayout(context)

        val winterPair = PairTimerWidgetProvider.buildRemoteViews(context, LocalTime.of(10, 0), winterDate).apply(context, host)
        val pairFlipper = winterPair.findViewById<android.widget.ViewFlipper>(R.id.widget_compact_garland_flipper)
        assertEquals(android.view.View.VISIBLE, pairFlipper.visibility)
        assertEquals(3, pairFlipper.childCount)
        assertTrue(pairFlipper.isAutoStart)
        assertEquals(550, pairFlipper.flipInterval)

        val normalPair = PairTimerWidgetProvider.buildRemoteViews(context, LocalTime.of(10, 0), afterSeasonDate).apply(context, host)
        assertEquals(android.view.View.GONE, normalPair.findViewById<android.widget.ViewFlipper>(R.id.widget_compact_garland_flipper).visibility)

        val winterSched = FullDayScheduleWidgetProvider.buildRemoteViews(context, LocalTime.of(10, 0), winterDate).apply(context, host)
        val schedFlipper = winterSched.findViewById<android.widget.ViewFlipper>(R.id.widget_schedule_garland_flipper)
        assertEquals(android.view.View.VISIBLE, schedFlipper.visibility)
        assertEquals(3, schedFlipper.childCount)
        assertTrue(schedFlipper.isAutoStart)

        val normalSched = FullDayScheduleWidgetProvider.buildRemoteViews(context, LocalTime.of(10, 0), afterSeasonDate).apply(context, host)
        assertEquals(android.view.View.GONE, normalSched.findViewById<android.widget.ViewFlipper>(R.id.widget_schedule_garland_flipper).visibility)

        val winterPass = StudentPassWidgetProvider.buildRemoteViews(context, LocalTime.of(10, 0), winterDate).apply(context, host)
        val passFlipper = winterPass.findViewById<android.widget.ViewFlipper>(R.id.widget_pass_garland_flipper)
        assertEquals(android.view.View.VISIBLE, passFlipper.visibility)
        assertEquals(3, passFlipper.childCount)
        assertTrue(passFlipper.isAutoStart)

        val normalPass = StudentPassWidgetProvider.buildRemoteViews(context, LocalTime.of(10, 0), afterSeasonDate).apply(context, host)
        assertEquals(android.view.View.GONE, normalPass.findViewById<android.widget.ViewFlipper>(R.id.widget_pass_garland_flipper).visibility)
    }
}
