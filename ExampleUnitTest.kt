package com.example

import com.example.data.model.DayOfWeekEnum
import com.example.data.model.SubstitutionType
import com.example.data.model.UserRole
import com.example.data.repository.HbkRepository
import com.example.ui.viewmodel.HbkViewModel
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class ExampleUnitTest {

    @Before
    fun setUp() {
        HbkRepository.selectGroup("Группа 9")
        HbkRepository.substitutions.value.forEach {
            HbkRepository.deleteSubstitution(it.id)
        }
    }

    @Test
    fun testInitialScheduleAndGroups() {
        val groups = HbkRepository.groups.value
        val groupNames = groups.map { it.name }
        // Course 2
        assertTrue(groupNames.contains("Группа 9"))
        assertTrue(groupNames.contains("Группа 8"))
        assertTrue(groupNames.contains("Группа 10"))
        assertTrue(groupNames.contains("Группа 11"))
        assertTrue(groupNames.contains("Группа 12"))
        assertTrue(groupNames.contains("Группа 17"))

        // Course 1
        assertTrue(groupNames.contains("Группа 19"))
        assertTrue(groupNames.contains("Группа 20"))
        assertTrue(groupNames.contains("Группа 21"))
        assertTrue(groupNames.contains("Группа 22"))
        assertTrue(groupNames.contains("Группа 23"))
        assertTrue(groupNames.contains("Группа 24"))

        // Course 3
        assertTrue(groupNames.contains("Группа 1"))
        assertTrue(groupNames.contains("Группа 2"))
        assertTrue(groupNames.contains("Группа 3"))
        assertTrue(groupNames.contains("Группа 4"))
        assertTrue(groupNames.contains("Группа 15"))
        assertTrue(groupNames.contains("Группа 18"))

        val grp9 = groups.first { it.name == "Группа 9" }
        assertFalse(grp9.isUnderDevelopment)
        assertEquals(2, grp9.course)

        val grp19 = groups.first { it.name == "Группа 19" }
        assertEquals(1, grp19.course)

        val grp1 = groups.first { it.name == "Группа 1" }
        assertEquals(3, grp1.course)

        // Verify schedule loading for group 19
        val grp19Mon = HbkRepository.getScheduleFor("Группа 19", DayOfWeekEnum.MON)
        assertTrue(grp19Mon.isNotEmpty())
        assertEquals("ФК и З", grp19Mon[0].subject)
        assertEquals("с/з", grp19Mon[0].room)

        // Verify schedule loading for group 1
        val grp1Mon = HbkRepository.getScheduleFor("Группа 1", DayOfWeekEnum.MON)
        assertTrue(grp1Mon.isNotEmpty())
        assertEquals("Основы эконом.", grp1Mon[0].subject)
        assertEquals("17", grp1Mon[0].room)

        val mondayLessons = HbkRepository.schedules.value[DayOfWeekEnum.MON]
        assertNotNull(mondayLessons)
        assertTrue(mondayLessons!!.isNotEmpty())
        assertEquals("Спецтехнол.", mondayLessons[0].subject)
    }

    @Test
    fun testEmptySubstitutionsAndNotifications() {
        // As requested by user: cleared initially
        assertTrue(HbkRepository.substitutions.value.isEmpty())
        assertTrue(HbkRepository.notifications.value.isEmpty())
    }

    @Test
    fun testProfileCustomization() {
        HbkRepository.signInWithGoogle("maksim.test@example.com", "Максим Иванов")
        HbkRepository.updateAvatar("avatar_3")
        HbkRepository.updateBanner("content://custom_banner.png", "custom")
        assertEquals("content://custom_banner.png", HbkRepository.userProfile.value.bannerUri)

        HbkRepository.setAvatarEffect("blue_electric")
        assertEquals("blue_electric", HbkRepository.userProfile.value.avatarEffect)

        HbkRepository.setLiveBannerEnabled(false)
        assertFalse(HbkRepository.userProfile.value.isLiveBanner)

        HbkRepository.resetProfileCustomization()
        assertEquals("Максим Иванов", HbkRepository.userProfile.value.name)
        assertEquals("avatar_3", HbkRepository.userProfile.value.avatarId)
        assertEquals("content://custom_banner.png", HbkRepository.userProfile.value.bannerUri)
        assertEquals("none", HbkRepository.userProfile.value.avatarEffect)
    }

    @Test
    fun testDeveloperAndLaryAdminAuth() {
        // Test developer
        HbkRepository.signInWithGoogle(HbkRepository.DEVELOPER_EMAIL, "Александр")
        val devProfile = HbkRepository.userProfile.value
        assertEquals("Владелец • Разработчик", devProfile.role)
        assertEquals(UserRole.OWNER, devProfile.userRole)
        assertTrue(devProfile.isDeveloper)
        assertTrue(devProfile.isAdmin)

        // Test larybusiness77@gmail.com
        HbkRepository.signInWithGoogle("larybusiness77@gmail.com", "Lary")
        val laryProfile = HbkRepository.userProfile.value
        assertTrue(laryProfile.isAdmin)

        // Test administrators list
        assertTrue(HbkRepository.administrators.value.any { it.contains("larybusiness77@gmail.com") })
        assertTrue(HbkRepository.administrators.value.any { it.contains(HbkRepository.DEVELOPER_EMAIL) })
    }

    @Test
    fun testSubstitutionsWorkflow() {
        val initialCount = HbkRepository.substitutions.value.size
        HbkRepository.addSubstitution(
            type = SubstitutionType.SUBSTITUTION,
            title = "Тест ➔ Практика",
            time = "12:00 – 12:45",
            room = "Каб. 5",
            isToday = true
        )
        val updatedCount = HbkRepository.substitutions.value.size
        assertEquals(initialCount + 1, updatedCount)
    }

    @Test
    fun testTimerFormatting() {
        val vm = HbkViewModel()
        val timerString = vm.formatSecondsToTimer(522)
        assertEquals("0 ч 08 мин", timerString)
    }
}
