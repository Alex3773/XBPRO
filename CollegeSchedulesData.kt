package com.example.data.repository

import com.example.data.model.CollegeGroup
import com.example.data.model.DayOfWeekEnum
import com.example.data.model.Lesson
import com.example.data.model.LessonStatus

/**
 * Complete official college schedules for 1st, 2nd, and 3rd Courses:
 * 1st Course: Groups 19, 20, 21, 22, 23, 24
 * 2nd Course: Groups 8, 9, 10, 11, 12, 17
 * 3rd Course: Groups 1, 2, 3, 4, 15, 18
 */
object CollegeSchedulesData {

    fun createLesson(num: Int, subject: String, room: String, course: Int = 2): Lesson {
        val times = if (course == 1) {
            when (num) {
                1 -> "09:00" to "09:45"
                2 -> "09:55" to "10:40"
                3 -> "10:50" to "11:35"
                4 -> "11:45" to "12:30"
                5 -> "13:35" to "14:20"
                6 -> "14:30" to "15:15"
                7 -> "15:25" to "16:10"
                8 -> "16:20" to "17:05"
                9 -> "17:15" to "18:00"
                else -> "09:00" to "09:45"
            }
        } else if (course == 3) {
            when (num) {
                1 -> "09:00" to "09:45"
                2 -> "09:55" to "10:40"
                3 -> "10:50" to "11:35"
                4 -> "11:45" to "12:30"
                5 -> "12:40" to "13:25"
                6 -> "13:35" to "14:20"
                7 -> "14:30" to "15:15"
                8 -> "15:25" to "16:10"
                9 -> "16:20" to "17:05"
                else -> "09:00" to "09:45"
            }
        } else {
            // Course 2
            when (num) {
                1 -> "09:00" to "09:45"
                2 -> "09:55" to "10:40"
                3 -> "10:50" to "11:35"
                4 -> "11:45" to "12:30"
                5 -> "12:40" to "13:25"
                6 -> "13:35" to "14:20"
                7 -> "14:30" to "15:15"
                8 -> "15:25" to "16:10"
                9 -> "16:20" to "17:05"
                else -> "09:00" to "09:45"
            }
        }
        val isFree = subject == "—" || subject.equals("ОБЕД", ignoreCase = true)
        val status = if (isFree) LessonStatus.FREE else LessonStatus.UPCOMING
        return Lesson(
            number = num,
            timeStart = times.first,
            timeEnd = times.second,
            subject = subject,
            room = room,
            teacher = "",
            status = status
        )
    }

    val defaultGroups: List<CollegeGroup> = listOf(
        // 1st Course (1 курс)
        CollegeGroup("g19", "Группа 19", 8, "17:05", isCurrent = false, isUnderDevelopment = false, course = 1),
        CollegeGroup("g20", "Группа 20", 8, "17:05", isCurrent = false, isUnderDevelopment = false, course = 1),
        CollegeGroup("g21", "Группа 21", 8, "17:05", isCurrent = false, isUnderDevelopment = false, course = 1),
        CollegeGroup("g22", "Группа 22", 8, "17:05", isCurrent = false, isUnderDevelopment = false, course = 1),
        CollegeGroup("g23", "Группа 23", 8, "17:05", isCurrent = false, isUnderDevelopment = false, course = 1),
        CollegeGroup("g24", "Группа 24", 8, "17:05", isCurrent = false, isUnderDevelopment = false, course = 1),

        // 2nd Course (2 курс)
        CollegeGroup("g8", "Группа 8", 8, "16:10", isCurrent = false, isUnderDevelopment = false, course = 2),
        CollegeGroup("g9", "Группа 9", 8, "16:10", isCurrent = true, isUnderDevelopment = false, course = 2),
        CollegeGroup("g10", "Группа 10", 8, "16:10", isCurrent = false, isUnderDevelopment = false, course = 2),
        CollegeGroup("g11", "Группа 11", 8, "16:10", isCurrent = false, isUnderDevelopment = false, course = 2),
        CollegeGroup("g12", "Группа 12", 8, "16:10", isCurrent = false, isUnderDevelopment = false, course = 2),
        CollegeGroup("g17", "Группа 17", 8, "16:10", isCurrent = false, isUnderDevelopment = false, course = 2),

        // 3rd Course (3 курс)
        CollegeGroup("g1", "Группа 1", 9, "17:05", isCurrent = false, isUnderDevelopment = false, course = 3),
        CollegeGroup("g2", "Группа 2", 9, "17:05", isCurrent = false, isUnderDevelopment = false, course = 3),
        CollegeGroup("g3", "Группа 3", 9, "17:05", isCurrent = false, isUnderDevelopment = false, course = 3),
        CollegeGroup("g4", "Группа 4", 9, "17:05", isCurrent = false, isUnderDevelopment = false, course = 3),
        CollegeGroup("g15", "Группа 15", 9, "17:05", isCurrent = false, isUnderDevelopment = false, course = 3),
        CollegeGroup("g18", "Группа 18", 8, "16:10", isCurrent = false, isUnderDevelopment = false, course = 3)
    )

    val allGroupNames: List<String> = defaultGroups.map { it.name }

    val baseSchedules: Map<String, Map<DayOfWeekEnum, List<Lesson>>> = buildMap {
        // ==================== 1 КУРС ====================

        // ГРУППА 19
        put("Группа 19", mapOf(
            DayOfWeekEnum.MON to listOf(
                createLesson(1, "ФК и З", "с/з", 1),
                createLesson(2, "Информатика", "4/5", 1),
                createLesson(3, "Математика", "11", 1),
                createLesson(4, "ОБЕД", "столовая", 1),
                createLesson(5, "Бел. лит.", "24", 1),
                createLesson(6, "Спецтехнология", "8", 1),
                createLesson(7, "МП/ДП", "16/17", 1)
            ),
            DayOfWeekEnum.TUE to listOf(
                createLesson(1, "Физика", "10", 1),
                createLesson(2, "Бел. лит.", "24", 1),
                createLesson(3, "Рус. лит.", "9", 1),
                createLesson(4, "ОБЕД", "столовая", 1),
                createLesson(5, "География", "32", 1),
                createLesson(6, "Математика", "11", 1),
                createLesson(7, "Спецтехнолог", "8", 1),
                createLesson(8, "Черчение", "17", 1)
            ),
            DayOfWeekEnum.WED to listOf(
                createLesson(1, "Ин. язык", "29/30", 1),
                createLesson(2, "Тов. пищ. прод.", "8", 1),
                createLesson(3, "ФК и З", "с/з", 1),
                createLesson(4, "ОБЕД", "столовая", 1),
                createLesson(5, "История Бел. в кон.", "6", 1),
                createLesson(6, "Химия", "31", 1),
                createLesson(7, "Спецтехнолог", "8", 1),
                createLesson(8, "Черчение", "17", 1)
            ),
            DayOfWeekEnum.THU to listOf(
                createLesson(1, "ФК и З", "с/з", 1),
                createLesson(2, "Ин. язык", "29/30", 1),
                createLesson(3, "Спецтехнолог", "8", 1),
                createLesson(4, "ОБЕД", "столовая", 1),
                createLesson(5, "Спецтехнолог", "8", 1),
                createLesson(6, "Биология", "23", 1),
                createLesson(7, "История Бел. в кон.", "6", 1),
                createLesson(8, "Математика", "11", 1)
            ),
            DayOfWeekEnum.FRI to listOf(
                createLesson(1, "География", "32", 1),
                createLesson(2, "Черчение", "17", 1),
                createLesson(3, "Химия", "31", 1),
                createLesson(4, "ОБЕД", "столовая", 1),
                createLesson(5, "Обществовед.", "6", 1),
                createLesson(6, "Рус. лит.", "9", 1),
                createLesson(7, "Математика", "11", 1)
            )
        ))

        // ГРУППА 20
        put("Группа 20", mapOf(
            DayOfWeekEnum.MON to listOf(
                createLesson(1, "История Бел. в кон.", "6", 1),
                createLesson(2, "Белорусская литература", "24", 1),
                createLesson(3, "Информатика", "4/5", 1),
                createLesson(4, "ОБЕД", "столовая", 1),
                createLesson(5, "Материаловедение", "21", 1),
                createLesson(6, "Русская литература", "9", 1),
                createLesson(7, "ФК и З", "с/з", 1)
            ),
            DayOfWeekEnum.TUE to listOf(
                createLesson(1, "ОТ", "3", 1),
                createLesson(2, "Физика", "10", 1),
                createLesson(3, "География", "32", 1),
                createLesson(4, "ОБЕД", "столовая", 1),
                createLesson(5, "ФК и З", "с/з", 1),
                createLesson(6, "Астрономия", "32", 1),
                createLesson(7, "Основы экономики", "17", 1),
                createLesson(8, "Белорусская литература", "24", 1)
            ),
            DayOfWeekEnum.WED to listOf(
                createLesson(1, "География", "32", 1),
                createLesson(2, "Информатика", "4/5", 1),
                createLesson(3, "Электротехника", "17", 1),
                createLesson(4, "ОБЕД", "столовая", 1),
                createLesson(5, "Математика", "11", 1),
                createLesson(6, "Биология", "23", 1),
                createLesson(7, "Математика", "11", 1),
                createLesson(8, "Иностранный язык", "29/30", 1)
            ),
            DayOfWeekEnum.THU to listOf(
                createLesson(1, "Черчение", "17", 1),
                createLesson(2, "Математика", "11", 1),
                createLesson(3, "ФК и З", "с/з", 1),
                createLesson(4, "ОБЕД", "столовая", 1),
                createLesson(5, "Материаловед.", "21", 1),
                createLesson(6, "Химия", "31", 1),
                createLesson(7, "Основы права", "13", 1),
                createLesson(8, "Бел. лит.", "24", 1)
            ),
            DayOfWeekEnum.FRI to listOf(
                createLesson(1, "ДП", "16", 1),
                createLesson(2, "География", "32", 1),
                createLesson(3, "Ин. язык", "29/30", 1),
                createLesson(4, "ОБЕД", "столовая", 1),
                createLesson(5, "ФК и З", "с/з", 1),
                createLesson(6, "Электротехника", "17", 1),
                createLesson(7, "Рус. лит.", "9", 1)
            )
        ))

        // ГРУППА 21
        put("Группа 21", mapOf(
            DayOfWeekEnum.MON to listOf(
                createLesson(1, "Белорусская литература", "24", 1),
                createLesson(2, "Физика", "10", 1),
                createLesson(3, "ДП", "16", 1),
                createLesson(4, "ОБЕД", "столовая", 1),
                createLesson(5, "ФК и З", "с/з", 1),
                createLesson(6, "География", "32", 1),
                createLesson(7, "Русская литература", "9", 1)
            ),
            DayOfWeekEnum.TUE to listOf(
                createLesson(1, "ФК и З", "с/з", 1),
                createLesson(2, "Основы экономики", "17", 1),
                createLesson(3, "Материаловедение", "21", 1),
                createLesson(4, "ОБЕД", "столовая", 1),
                createLesson(5, "Иностранный язык", "29/30", 1),
                createLesson(6, "Русская литература", "17", 1),
                createLesson(7, "Химия", "11", 1),
                createLesson(8, "Биология", "24", 1)
            ),
            DayOfWeekEnum.WED to listOf(
                createLesson(1, "Электротехника", "17", 1),
                createLesson(2, "ОТ", "3", 1),
                createLesson(3, "Обществоведение", "9", 1),
                createLesson(4, "ОБЕД", "столовая", 1),
                createLesson(5, "История Беларуси в контексте", "6", 1),
                createLesson(6, "Иностранный язык", "29/30", 1),
                createLesson(7, "Черчение", "17", 1),
                createLesson(8, "Математика", "11", 1)
            ),
            DayOfWeekEnum.THU to listOf(
                createLesson(1, "Белорусская литература", "24", 1),
                createLesson(2, "История Беларуси в контексте", "6", 1),
                createLesson(3, "Устр. и экспл. сам. маш.", "15", 1),
                createLesson(4, "ОБЕД", "столовая", 1),
                createLesson(5, "ДП", "16", 1),
                createLesson(6, "Математика", "11", 1),
                createLesson(7, "ФК и З", "с/з", 1),
                createLesson(8, "География", "32", 1)
            ),
            DayOfWeekEnum.FRI to listOf(
                createLesson(1, "Математика", "—", 1),
                createLesson(2, "ФК и З", "с/з", 1),
                createLesson(3, "География", "32", 1),
                createLesson(4, "ОБЕД", "столовая", 1),
                createLesson(5, "Химия", "31", 1),
                createLesson(6, "Устр. сам. машин", "15", 1),
                createLesson(7, "ДП", "16", 1)
            )
        ))

        // ГРУППА 22
        put("Группа 22", mapOf(
            DayOfWeekEnum.MON to listOf(
                createLesson(1, "Информатика", "4/5", 1),
                createLesson(2, "Математика", "11", 1),
                createLesson(3, "Русская литература", "9", 1),
                createLesson(4, "ОБЕД", "столовая", 1),
                createLesson(5, "Основы права", "13", 1),
                createLesson(6, "Устр. и экспл. кол. трактора", "13", 1),
                createLesson(7, "Устр. и экспл. кол. трактора", "13", 1)
            ),
            DayOfWeekEnum.TUE to listOf(
                createLesson(1, "Основы экономики", "17", 1),
                createLesson(2, "ФК и З", "с/з", 1),
                createLesson(3, "Электротехника", "17", 1),
                createLesson(4, "ОБЕД", "столовая", 1),
                createLesson(5, "Биология", "23", 1),
                createLesson(6, "Белорусская литература", "24", 1),
                createLesson(7, "ОТ", "3", 1),
                createLesson(8, "ДП", "16", 1)
            ),
            DayOfWeekEnum.WED to listOf(
                createLesson(1, "Информатика", "4/5", 1),
                createLesson(2, "Электротехника", "17", 1),
                createLesson(3, "Черчение", "17", 1),
                createLesson(4, "ОБЕД", "столовая", 1),
                createLesson(5, "Информатика", "4/5", 1),
                createLesson(6, "Электротехника", "17", 1),
                createLesson(7, "Черчение", "17", 1),
                createLesson(8, "Биология", "23", 1)
            ),
            DayOfWeekEnum.THU to listOf(
                createLesson(1, "Черчение", "17", 1),
                createLesson(2, "Математика", "11", 1),
                createLesson(3, "Устр. и экспл. сам. маш.", "15", 1),
                createLesson(4, "ОБЕД", "столовая", 1),
                createLesson(5, "История Беларуси в контексте", "6", 1),
                createLesson(6, "ОТ", "3", 1),
                createLesson(7, "Математика", "11", 1),
                createLesson(8, "Устр. и экспл. сам. маш.", "15", 1)
            ),
            DayOfWeekEnum.FRI to listOf(
                createLesson(1, "Материаловедение", "21", 1),
                createLesson(2, "Математика", "11", 1),
                createLesson(3, "ФК и З", "с/з", 1),
                createLesson(4, "ОБЕД", "столовая", 1),
                createLesson(5, "География", "32", 1),
                createLesson(6, "Химия", "31", 1),
                createLesson(7, "Устр. и экспл. сам. маш.", "15", 1)
            )
        ))

        // ГРУППА 23
        put("Группа 23", mapOf(
            DayOfWeekEnum.MON to listOf(
                createLesson(1, "Обществоведение", "8", 1),
                createLesson(2, "ФК и З", "с/з", 1),
                createLesson(3, "Физика", "10", 1),
                createLesson(4, "ОБЕД", "столовая", 1),
                createLesson(5, "География", "32", 1),
                createLesson(6, "Математика", "11", 1),
                createLesson(7, "Математика", "11", 1)
            ),
            DayOfWeekEnum.TUE to listOf(
                createLesson(1, "Русская литература", "9", 1),
                createLesson(2, "Математика", "11", 1),
                createLesson(3, "История Беларуси в контексте", "6", 1),
                createLesson(4, "ОБЕД", "столовая", 1),
                createLesson(5, "Русский язык", "9", 1),
                createLesson(6, "ФК и З", "с/з", 1),
                createLesson(7, "Белорусская литература", "24", 1),
                createLesson(8, "ОТ", "3", 1)
            ),
            DayOfWeekEnum.WED to listOf(
                createLesson(1, "ФК и З", "с/з", 1),
                createLesson(2, "Математика", "11", 1),
                createLesson(3, "История Беларуси в контексте", "6", 1),
                createLesson(4, "ОБЕД", "столовая", 1),
                createLesson(5, "ФК и З", "с/з", 1),
                createLesson(6, "Математика", "11", 1),
                createLesson(7, "Химия", "31", 1),
                createLesson(8, "ОТ", "3", 1)
            ),
            DayOfWeekEnum.THU to listOf(
                createLesson(1, "ЗНиТ", "3", 1),
                createLesson(2, "Обществоведение", "8", 1),
                createLesson(3, "Иностранный язык", "29/30", 1),
                createLesson(4, "ОБЕД", "столовая", 1),
                createLesson(5, "Обществоведение", "8", 1),
                createLesson(6, "Иностранный язык", "29/30", 1),
                createLesson(7, "История Беларуси в контексте", "6", 1),
                createLesson(8, "Деловой комплекс", "14", 1)
            ),
            DayOfWeekEnum.FRI to listOf(
                createLesson(1, "Деловой комплекс", "14", 1),
                createLesson(2, "Русская литература", "9", 1),
                createLesson(3, "Математика", "11", 1),
                createLesson(4, "ОБЕД", "столовая", 1),
                createLesson(5, "Русская литература", "9", 1),
                createLesson(6, "География", "32", 1),
                createLesson(7, "Устр. агр. и тех. обор.", "1", 1)
            )
        ))

        // ГРУППА 24
        put("Группа 24", mapOf(
            DayOfWeekEnum.MON to listOf(
                createLesson(1, "Математика", "11", 1),
                createLesson(2, "ДП", "16", 1),
                createLesson(3, "ФК и З", "с/з", 1),
                createLesson(4, "ОБЕД", "столовая", 1),
                createLesson(5, "Русская литература", "9", 1),
                createLesson(6, "Деловой комплекс", "14", 1),
                createLesson(7, "Белорусская литература", "17", 1)
            ),
            DayOfWeekEnum.TUE to listOf(
                createLesson(1, "Русская литература", "9", 1),
                createLesson(2, "Деловой комплекс", "14", 1),
                createLesson(3, "Белорусская литература", "17", 1),
                createLesson(4, "ОБЕД", "столовая", 1),
                createLesson(5, "Биология", "23", 1),
                createLesson(6, "География", "32", 1),
                createLesson(7, "Математика", "11", 1)
            ),
            DayOfWeekEnum.WED to listOf(
                createLesson(1, "Химия", "31", 1),
                createLesson(2, "Иностранный язык", "29/30", 1),
                createLesson(3, "Материаловедение", "21", 1),
                createLesson(4, "ОБЕД", "столовая", 1),
                createLesson(5, "Физика", "10", 1),
                createLesson(6, "Информатика", "4/5", 1),
                createLesson(7, "Биология", "23", 1),
                createLesson(8, "Обществоведение", "9", 1)
            ),
            DayOfWeekEnum.THU to listOf(
                createLesson(1, "Математика", "11", 1),
                createLesson(2, "ОТ", "3", 1),
                createLesson(3, "Черчение", "17", 1),
                createLesson(4, "ОБЕД", "столовая", 1),
                createLesson(5, "ФК и З", "с/з", 1),
                createLesson(6, "Иностранный язык", "29/30", 1),
                createLesson(7, "Деловой комплекс", "14", 1),
                createLesson(8, "Электротехника", "17", 1)
            ),
            DayOfWeekEnum.FRI to listOf(
                createLesson(1, "Электротехника", "17", 1),
                createLesson(2, "ДП", "16", 1),
                createLesson(3, "Физика", "10", 1),
                createLesson(4, "ОБЕД", "столовая", 1),
                createLesson(5, "Математика", "11", 1),
                createLesson(6, "Математика", "11", 1),
                createLesson(7, "География", "32", 1)
            )
        ))

        // ==================== 2 КУРС ====================

        // ГРУППА 8
        put("Группа 8", mapOf(
            DayOfWeekEnum.MON to listOf(
                createLesson(1, "Физика", "11", 2),
                createLesson(2, "Русская литература", "9", 2),
                createLesson(3, "Белорусская литература", "24", 2),
                createLesson(4, "Спецтех", "8", 2),
                createLesson(5, "ОБЕД", "—", 2),
                createLesson(6, "ФК и З", "с/з", 2),
                createLesson(7, "История Бел", "6", 2),
                createLesson(8, "—", "—", 2)
            ),
            DayOfWeekEnum.TUE to listOf(
                createLesson(1, "Белорусская литература", "24", 2),
                createLesson(2, "Русская литература", "9", 2),
                createLesson(3, "ОТ", "3", 2),
                createLesson(4, "Основы права", "18", 2),
                createLesson(5, "ОБЕД", "—", 2),
                createLesson(6, "Биология", "23", 2),
                createLesson(7, "Биология", "23", 2),
                createLesson(8, "Спецтех", "8", 2)
            ),
            DayOfWeekEnum.WED to listOf(
                createLesson(1, "Спецтех", "8", 2),
                createLesson(2, "Физика", "10", 2),
                createLesson(3, "История Бел в кон", "6", 2),
                createLesson(4, "Химия", "31", 2),
                createLesson(5, "ОБЕД", "—", 2),
                createLesson(6, "Спецтех", "8", 2),
                createLesson(7, "Химия", "31", 2),
                createLesson(8, "Математика", "11", 2)
            ),
            DayOfWeekEnum.THU to listOf(
                createLesson(1, "Химия", "31", 2),
                createLesson(2, "Обществовед.", "18", 2),
                createLesson(3, "Обществовед.", "18", 2),
                createLesson(4, "Математика", "11", 2),
                createLesson(5, "ОБЕД", "—", 2),
                createLesson(6, "ДП/МП", "16/17", 2),
                createLesson(7, "ДП/МП", "16/17", 2),
                createLesson(8, "Спецтех", "8", 2)
            ),
            DayOfWeekEnum.FRI to listOf(
                createLesson(1, "Основы права", "6", 2),
                createLesson(2, "Основы права", "6", 2),
                createLesson(3, "Биология", "23", 2),
                createLesson(4, "ФК и З", "с/з", 2),
                createLesson(5, "ОБЕД", "—", 2),
                createLesson(6, "Спецтех", "8", 2),
                createLesson(7, "Спецтех", "8", 2),
                createLesson(8, "—", "—", 2)
            )
        ))

        // ГРУППА 9
        put("Группа 9", mapOf(
            DayOfWeekEnum.MON to listOf(
                createLesson(1, "Спецтехнол.", "21", 2),
                createLesson(2, "Спецтехнол.", "21", 2),
                createLesson(3, "Устр. экспл. авто", "7", 2),
                createLesson(4, "Уст. агр. Т и О", "1", 2),
                createLesson(5, "ОБЕД", "—", 2),
                createLesson(6, "Белорусская литература", "24", 2),
                createLesson(7, "География", "32", 2),
                createLesson(8, "—", "—", 2)
            ),
            DayOfWeekEnum.TUE to listOf(
                createLesson(1, "Математика", "11", 2),
                createLesson(2, "ДП", "16", 2),
                createLesson(3, "Белорусская литература", "24", 2),
                createLesson(4, "ОТ", "3", 2),
                createLesson(5, "ОБЕД", "—", 2),
                createLesson(6, "История Бел в кон", "6", 2),
                createLesson(7, "Пр. черчение", "32/21", 2),
                createLesson(8, "География", "32", 2)
            ),
            DayOfWeekEnum.WED to listOf(
                createLesson(1, "Обществоведение", "13", 2),
                createLesson(2, "История Бел в кон", "6", 2),
                createLesson(3, "Физика", "10", 2),
                createLesson(4, "Белорусская литература", "24", 2),
                createLesson(5, "ОБЕД", "—", 2),
                createLesson(6, "ФК и З", "с/з", 2),
                createLesson(7, "ПДД", "7", 2),
                createLesson(8, "Русская литература", "9", 2)
            ),
            DayOfWeekEnum.THU to listOf(
                createLesson(1, "Пр. информатика", "4/5", 2),
                createLesson(2, "ФК и З", "с/з", 2),
                createLesson(3, "Химия", "31", 2),
                createLesson(4, "География", "32", 2),
                createLesson(5, "ОБЕД", "—", 2),
                createLesson(6, "Математика", "11", 2),
                createLesson(7, "Биология", "23", 2),
                createLesson(8, "Ин. язык", "29/30", 2)
            ),
            DayOfWeekEnum.FRI to listOf(
                createLesson(1, "Физика", "10", 2),
                createLesson(2, "Спецтехнол.", "21", 2),
                createLesson(3, "Русская литература", "9", 2),
                createLesson(4, "Ин. язык", "29/30", 2),
                createLesson(5, "ОБЕД", "—", 2),
                createLesson(6, "ПДД", "7", 2),
                createLesson(7, "Устр. экспл. авто", "7", 2),
                createLesson(8, "—", "—", 2)
            )
        ))

        // ГРУППА 10
        put("Группа 10", mapOf(
            DayOfWeekEnum.MON to listOf(
                createLesson(1, "ДП", "16", 2),
                createLesson(2, "Математика", "11", 2),
                createLesson(3, "ОТ", "3", 2),
                createLesson(4, "Биология", "23", 2),
                createLesson(5, "ОБЕД", "—", 2),
                createLesson(6, "Химия", "31", 2),
                createLesson(7, "Спецтехнол.", "8", 2),
                createLesson(8, "—", "—", 2)
            ),
            DayOfWeekEnum.TUE to listOf(
                createLesson(1, "География", "32", 2),
                createLesson(2, "ФК и З", "с/з", 2),
                createLesson(3, "Математика", "11", 2),
                createLesson(4, "Русская литература", "9", 2),
                createLesson(5, "ОБЕД", "—", 2),
                createLesson(6, "Белорусская литература", "24", 2),
                createLesson(7, "Спецтехнол.", "8", 2),
                createLesson(8, "Спецтехнол.", "8", 2)
            ),
            DayOfWeekEnum.WED to listOf(
                createLesson(1, "История Бел в кон", "6", 2),
                createLesson(2, "ДП", "16", 2),
                createLesson(3, "Математика", "11", 2),
                createLesson(4, "География", "32", 2),
                createLesson(5, "ОБЕД", "—", 2),
                createLesson(6, "ФК и З", "с/з", 2),
                createLesson(7, "Черчение", "17", 2),
                createLesson(8, "—", "—", 2)
            ),
            DayOfWeekEnum.THU to listOf(
                createLesson(1, "Ин. язык", "29/30", 2),
                createLesson(2, "Физика", "10", 2),
                createLesson(3, "Русская литература", "9", 2),
                createLesson(4, "Химия", "31", 2),
                createLesson(5, "ОБЕД", "—", 2),
                createLesson(6, "Устр. экспл. авто", "7", 2),
                createLesson(7, "Спецтехнол.", "8", 2),
                createLesson(8, "—", "—", 2)
            ),
            DayOfWeekEnum.FRI to listOf(
                createLesson(1, "Белорусская литература", "24", 2),
                createLesson(2, "Биология", "23", 2),
                createLesson(3, "История Бел в кон", "6", 2),
                createLesson(4, "Спецтехнол.", "8", 2),
                createLesson(5, "ОБЕД", "—", 2),
                createLesson(6, "Математика", "11", 2),
                createLesson(7, "Физика", "10", 2),
                createLesson(8, "—", "—", 2)
            )
        ))

        // ГРУППА 11
        put("Группа 11", mapOf(
            DayOfWeekEnum.MON to listOf(
                createLesson(1, "География", "32", 2),
                createLesson(2, "Устр. агр. тех. об.", "1", 2),
                createLesson(3, "ОТ", "3", 2),
                createLesson(4, "История Бел в кон", "6", 2),
                createLesson(5, "ОБЕД", "—", 2),
                createLesson(6, "Физика", "10", 2),
                createLesson(7, "Белорусская литература", "3", 2),
                createLesson(8, "—", "—", 2)
            ),
            DayOfWeekEnum.TUE to listOf(
                createLesson(1, "ДП", "16", 2),
                createLesson(2, "Устр. агр. тех. об.", "1", 2),
                createLesson(3, "ФК и З", "с/з", 2),
                createLesson(4, "Математика", "15", 2),
                createLesson(5, "ОБЕД", "—", 2),
                createLesson(6, "Ин. язык", "29/30", 2),
                createLesson(7, "История Бел в кон", "6", 2),
                createLesson(8, "Уст. сам. к Ф", "15", 2)
            ),
            DayOfWeekEnum.WED to listOf(
                createLesson(1, "Русская литература", "18", 2),
                createLesson(2, "Белорусская литература", "3", 2),
                createLesson(3, "Химия", "31", 2),
                createLesson(4, "ФК и З", "с/з", 2),
                createLesson(5, "ОБЕД", "—", 2),
                createLesson(6, "Ин. язык", "29/30", 2),
                createLesson(7, "Физика", "10", 2),
                createLesson(8, "ОУТС и БД", "2", 2)
            ),
            DayOfWeekEnum.THU to listOf(
                createLesson(1, "Обществоведение", "6", 2),
                createLesson(2, "Пр. информатика", "4/5", 2),
                createLesson(3, "ПДД", "7", 2),
                createLesson(4, "Устр. экспл. авто", "7", 2),
                createLesson(5, "ОБЕД", "—", 2),
                createLesson(6, "Пр. черчение", "21/32", 2),
                createLesson(7, "ФК и З", "с/з", 2),
                createLesson(8, "Математика", "14", 2)
            ),
            DayOfWeekEnum.FRI to listOf(
                createLesson(1, "ПДД", "7", 2),
                createLesson(2, "Устр. экспл. авто", "7", 2),
                createLesson(3, "Математика", "15", 2),
                createLesson(4, "География", "32", 2),
                createLesson(5, "ОБЕД", "—", 2),
                createLesson(6, "Физика", "10", 2),
                createLesson(7, "Ин. язык", "29/30", 2),
                createLesson(8, "—", "—", 2)
            )
        ))

        // ГРУППА 12
        put("Группа 12", mapOf(
            DayOfWeekEnum.MON to listOf(
                createLesson(1, "Спецтехнол.", "8", 2),
                createLesson(2, "Спецтехнол.", "8", 2),
                createLesson(3, "История Бел в кон", "6", 2),
                createLesson(4, "Математика", "11", 2),
                createLesson(5, "ОБЕД", "—", 2),
                createLesson(6, "Физика", "10", 2),
                createLesson(7, "ДП", "16", 2),
                createLesson(8, "—", "—", 2)
            ),
            DayOfWeekEnum.TUE to listOf(
                createLesson(1, "Русская литература", "9", 2),
                createLesson(2, "Белорусская литература", "24", 2),
                createLesson(3, "Химия", "31", 2),
                createLesson(4, "Биология", "23", 2),
                createLesson(5, "ОБЕД", "—", 2),
                createLesson(6, "ФК и З", "с/з", 2),
                createLesson(7, "Черчение", "17", 2),
                createLesson(8, "—", "—", 2)
            ),
            DayOfWeekEnum.WED to listOf(
                createLesson(1, "Математика", "11", 2),
                createLesson(2, "География", "32", 2),
                createLesson(3, "ОТ", "3", 2),
                createLesson(4, "Ин. язык", "29/30", 2),
                createLesson(5, "ОБЕД", "—", 2),
                createLesson(6, "Устр. экспл. авто", "7", 2),
                createLesson(7, "Биология", "23", 2),
                createLesson(8, "—", "—", 2)
            ),
            DayOfWeekEnum.THU to listOf(
                createLesson(1, "ДП", "16", 2),
                createLesson(2, "Химия", "31", 2),
                createLesson(3, "История Бел в кон", "6", 2),
                createLesson(4, "Физика", "10", 2),
                createLesson(5, "ОБЕД", "—", 2),
                createLesson(6, "ФК и З", "с/з", 2),
                createLesson(7, "Спецтехнол.", "8", 2),
                createLesson(8, "—", "—", 2)
            ),
            DayOfWeekEnum.FRI to listOf(
                createLesson(1, "География", "32", 2),
                createLesson(2, "Математика", "11", 2),
                createLesson(3, "Русская литература", "9", 2),
                createLesson(4, "Белорусская литература", "24", 2),
                createLesson(5, "ОБЕД", "—", 2),
                createLesson(6, "Спецтехнол.", "8", 2),
                createLesson(7, "Спецтехнол.", "8", 2),
                createLesson(8, "—", "—", 2)
            )
        ))

        // ГРУППА 17
        put("Группа 17", mapOf(
            DayOfWeekEnum.MON to listOf(
                createLesson(1, "Устр. сам. кл.", "13", 2),
                createLesson(2, "История Бел в кон", "6", 2),
                createLesson(3, "География", "32", 2),
                createLesson(4, "Физика", "10", 2),
                createLesson(5, "ОБЕД", "—", 2),
                createLesson(6, "ОТ", "3", 2),
                createLesson(7, "Прикл. информ.", "4/5", 2),
                createLesson(8, "—", "—", 2)
            ),
            DayOfWeekEnum.TUE to listOf(
                createLesson(1, "Устр. сам. кл.", "13", 2),
                createLesson(2, "Математика", "15", 2),
                createLesson(3, "Биология", "23", 2),
                createLesson(4, "ФК и З", "с/з", 2),
                createLesson(5, "ОБЕД", "—", 2),
                createLesson(6, "Устр. сам к CDF", "2", 2),
                createLesson(7, "Ин. язык", "29/30", 2),
                createLesson(8, "Устр. агр. тех. и об.", "1", 2)
            ),
            DayOfWeekEnum.WED to listOf(
                createLesson(1, "Уст. тр. и сам CDF", "15", 2),
                createLesson(2, "Белорусская литература", "24", 2),
                createLesson(3, "География", "32", 2),
                createLesson(4, "Русская литература", "18", 2),
                createLesson(5, "ОБЕД", "—", 2),
                createLesson(6, "История Бел в кон", "6", 2),
                createLesson(7, "ФК и З", "с/з", 2),
                createLesson(8, "Математика", "14", 2)
            ),
            DayOfWeekEnum.THU to listOf(
                createLesson(1, "География", "32", 2),
                createLesson(2, "ПДД", "7", 2),
                createLesson(3, "Ин. язык", "29/30", 2),
                createLesson(4, "Устр. агр. тех. и об.", "1", 2),
                createLesson(5, "ОБЕД", "—", 2),
                createLesson(6, "Белорусская литература", "24", 2),
                createLesson(7, "Математика", "15", 2),
                createLesson(8, "Химия", "31", 2)
            ),
            DayOfWeekEnum.FRI to listOf(
                createLesson(1, "Русская литература", "18", 2),
                createLesson(2, "Биология", "23", 2),
                createLesson(3, "Устр. экспл. авто", "14", 2),
                createLesson(4, "Физика", "10", 2),
                createLesson(5, "ОБЕД", "—", 2),
                createLesson(6, "Устр. агр. тех. и об.", "1", 2),
                createLesson(7, "ФК и З", "с/з", 2),
                createLesson(8, "—", "—", 2)
            )
        ))

        // ==================== 3 КУРС ====================

        // ГРУППА 1
        put("Группа 1", mapOf(
            DayOfWeekEnum.MON to listOf(
                createLesson(1, "Основы эконом.", "17", 3),
                createLesson(2, "Основы эконом.", "17", 3),
                createLesson(3, "Тов. не прод. т.", "18", 3),
                createLesson(4, "ФК и З", "с/з", 3),
                createLesson(5, "ОБЕД", "столовая", 3),
                createLesson(6, "Ин. язык в пр.", "29/30", 3),
                createLesson(7, "Ин. язык в пр.", "29/30", 3),
                createLesson(8, "ЗНиТ", "17", 3),
                createLesson(9, "Тов. не прод. т.", "18", 3)
            ),
            DayOfWeekEnum.TUE to listOf(
                createLesson(1, "Тов. не прод. т.", "18", 3),
                createLesson(2, "Тов. не прод. т.", "18", 3),
                createLesson(3, "Ин. язык в пр.", "29/30", 3),
                createLesson(4, "Торг. оборуд.", "18", 3),
                createLesson(5, "ОБЕД", "столовая", 3),
                createLesson(6, "Орг. и тех. торг.", "18", 3),
                createLesson(7, "Орг. и тех. торг.", "18", 3),
                createLesson(8, "Орг. и тех. торг.", "18", 3),
                createLesson(9, "Орг. и тех. торг.", "18", 3)
            ),
            DayOfWeekEnum.WED to listOf(
                createLesson(1, "Основы эконом.", "17", 3),
                createLesson(2, "Торг. оборуд.", "8", 3),
                createLesson(3, "Торг. оборуд.", "8", 3),
                createLesson(5, "ОБЕД", "столовая", 3),
                createLesson(6, "Дел. ком.", "18", 3),
                createLesson(7, "Дел. ком.", "18", 3),
                createLesson(8, "Орг. и тех. торг.", "18", 3),
                createLesson(9, "Орг. и тех. торг.", "18", 3)
            ),
            DayOfWeekEnum.THU to listOf(
                createLesson(1, "Торг. оборуд.", "18", 3),
                createLesson(2, "Торг. оборуд.", "18", 3),
                createLesson(3, "Повар. оборуд.", "4/5", 3),
                createLesson(4, "Ин. язык в пр.", "29/30", 3),
                createLesson(5, "ОБЕД", "столовая", 3),
                createLesson(6, "ФК и З", "с/з", 3),
                createLesson(7, "Орг. и тех. торг.", "8", 3),
                createLesson(8, "Основы эконом.", "17", 3),
                createLesson(9, "Пр. информат.", "4/5", 3)
            ),
            DayOfWeekEnum.FRI to listOf(
                createLesson(1, "Ин. язык в пр.", "29/30", 3),
                createLesson(2, "Ин. язык в пр.", "29/30", 3),
                createLesson(3, "Основы эконом.", "17", 3),
                createLesson(4, "Основы эконом.", "17", 3),
                createLesson(5, "ОБЕД", "столовая", 3),
                createLesson(6, "ФК и З", "с/з", 3),
                createLesson(7, "ЗНиТ", "17", 3),
                createLesson(8, "Тов. прод. тов.", "8", 3),
                createLesson(9, "Тов. прод. тов.", "8", 3)
            )
        ))

        // ГРУППА 2
        put("Группа 2", mapOf(
            DayOfWeekEnum.MON to listOf(
                createLesson(1, "Устр. и экс. авт.", "7", 3),
                createLesson(2, "Устр. и экс. авт.", "7", 3),
                createLesson(3, "Устр. кол. тракт.", "25", 3),
                createLesson(4, "ПДД", "7", 3),
                createLesson(5, "ОБЕД", "столовая", 3),
                createLesson(6, "ПДД", "7", 3),
                createLesson(7, "Устр. и экс. авт.", "7", 3),
                createLesson(8, "Пер. пом. пост.", "16", 3),
                createLesson(9, "ФК и З", "с/з", 3)
            ),
            DayOfWeekEnum.TUE to listOf(
                createLesson(1, "Устр. агр. тех. об.", "1", 3),
                createLesson(2, "Тех. и орг. мех. р.", "13", 3),
                createLesson(3, "ПДД", "7", 3),
                createLesson(4, "ПДД", "7", 3),
                createLesson(5, "ОБЕД", "столовая", 3),
                createLesson(6, "Устр. агр. тех. об.", "1", 3),
                createLesson(7, "Устр. агр. тех. об.", "1", 3),
                createLesson(8, "Тех. и орг. мех. р.", "13", 3),
                createLesson(9, "Тех. и орг. мех. р.", "13", 3)
            ),
            DayOfWeekEnum.WED to listOf(
                createLesson(1, "ПДД", "7", 3),
                createLesson(2, "Устр. и экс. авт.", "7", 3),
                createLesson(3, "Устр. и экс. авт.", "7", 3),
                createLesson(5, "ОБЕД", "столовая", 3),
                createLesson(6, "Устр. кол. тракт.", "25", 3),
                createLesson(7, "Устр. агр. тех. об.", "1", 3),
                createLesson(8, "ФК и З", "с/з", 3),
                createLesson(9, "Устр. агр. тех. об.", "1", 3)
            ),
            DayOfWeekEnum.THU to listOf(
                createLesson(1, "Тех. и орг. мех. р.", "13", 3),
                createLesson(2, "Тех. и орг. мех. р.", "13", 3),
                createLesson(3, "Устр. кол. тракт.", "25", 3),
                createLesson(4, "Устр. кол. тракт.", "25", 3),
                createLesson(5, "ОБЕД", "столовая", 3),
                createLesson(6, "Устр. агр. тех. об.", "1", 3),
                createLesson(7, "Устр. эксп. авто", "7", 3),
                createLesson(8, "Разн. эксп. авто", "7", 3),
                createLesson(9, "ФК и З", "с/з", 3)
            ),
            DayOfWeekEnum.FRI to listOf(
                createLesson(1, "Тех. и орг. мех. р.", "13", 3),
                createLesson(2, "Тех. и орг. мех. р.", "13", 3),
                createLesson(3, "Устр. и экс. авто", "2", 3),
                createLesson(4, "Устр. и экс. авто", "2", 3),
                createLesson(5, "ОБЕД", "столовая", 3),
                createLesson(6, "Устр. кол. тракт.", "25", 3),
                createLesson(7, "Устр. кол. тракт.", "25", 3),
                createLesson(8, "ПДД", "7", 3),
                createLesson(9, "ПДД", "7", 3)
            )
        ))

        // ГРУППА 3
        put("Группа 3", mapOf(
            DayOfWeekEnum.MON to listOf(
                createLesson(1, "Устр. и эк. авто", "2", 3),
                createLesson(2, "Устр. и эк. авто", "2", 3),
                createLesson(3, "ЗНиТ", "17", 3),
                createLesson(4, "Пер. пом. пост.", "16", 3),
                createLesson(5, "ОБЕД", "столовая", 3),
                createLesson(6, "Уст. сам. маш. Е", "1", 3),
                createLesson(7, "Уст. сам. маш. Е", "1", 3),
                createLesson(8, "ФК и З", "с/з", 3),
                createLesson(9, "Дел. ком.", "14", 3)
            ),
            DayOfWeekEnum.TUE to listOf(
                createLesson(1, "ПДД", "7", 3),
                createLesson(2, "ПДД", "7", 3),
                createLesson(3, "Устр. и эк. авто", "2", 3),
                createLesson(4, "Устр. и эк. авто", "2", 3),
                createLesson(5, "ОБЕД", "столовая", 3),
                createLesson(6, "Уст. сам. маш. Е", "15", 3),
                createLesson(7, "Уст. сам. маш. Е", "15", 3),
                createLesson(8, "Прав. осн. ДД", "2", 3),
                createLesson(9, "Устр. и эк. авто", "2", 3)
            ),
            DayOfWeekEnum.WED to listOf(
                createLesson(1, "Дел. ком.", "14", 3),
                createLesson(2, "Устр. и эк. авто", "2", 3),
                createLesson(3, "Устр. и эк. авто", "2", 3),
                createLesson(5, "ОБЕД", "столовая", 3),
                createLesson(6, "Уст. сам. м. F", "13", 3),
                createLesson(7, "Тех. пр. р. с. ам. м.", "15", 3),
                createLesson(8, "Тех. пр. р. с. ам. м.", "15", 3),
                createLesson(9, "ФК и З", "с/з", 3)
            ),
            DayOfWeekEnum.THU to listOf(
                createLesson(1, "Устр. и эк. авто", "2", 3),
                createLesson(2, "Устр. и эк. авто", "2", 3),
                createLesson(3, "Устр. кол. трак.", "2", 3),
                createLesson(4, "Устр. кол. трак.", "2", 3),
                createLesson(5, "ОБЕД", "столовая", 3),
                createLesson(6, "ПДД", "7", 3),
                createLesson(7, "Устр. агр. тех.", "1", 3),
                createLesson(8, "ФК и З", "с/з", 3),
                createLesson(9, "ПДД", "7", 3)
            ),
            DayOfWeekEnum.FRI to listOf(
                createLesson(1, "Уст. сам. маш. Е", "1", 3),
                createLesson(2, "Уст. сам. маш. Е", "1", 3),
                createLesson(3, "Устр. и эк. авто", "2", 3),
                createLesson(4, "Устр. и эк. авто", "2", 3),
                createLesson(5, "ОБЕД", "столовая", 3),
                createLesson(6, "ТО и рем. к. тр.", "14", 3),
                createLesson(7, "ТО и рем. к. тр.", "14", 3),
                createLesson(8, "Устр. агр. тех.", "1", 3),
                createLesson(9, "Устр. агр. тех.", "1", 3)
            )
        ))

        // ГРУППА 4
        put("Группа 4", mapOf(
            DayOfWeekEnum.MON to listOf(
                createLesson(1, "Устр. и эк. авт.", "25", 3),
                createLesson(2, "Устр. и эк. авт.", "25", 3),
                createLesson(3, "Устр. кол. трак.", "2", 3),
                createLesson(4, "Основы эконом.", "17", 3),
                createLesson(5, "ОБЕД", "столовая", 3),
                createLesson(6, "Пер. пом. пост.", "16", 3),
                createLesson(7, "Устр. агр. тех. об.", "1", 3),
                createLesson(8, "ПДД", "7", 3),
                createLesson(9, "ПДД", "7", 3)
            ),
            DayOfWeekEnum.TUE to listOf(
                createLesson(1, "ТО и рем. кол. тр.", "14", 3),
                createLesson(2, "Уст. кол. трак.", "2", 3),
                createLesson(3, "Уст. сам. м. CDF", "15", 3),
                createLesson(4, "Основы эконом.", "17", 3),
                createLesson(5, "ОБЕД", "столовая", 3),
                createLesson(6, "Основы эконом.", "17", 3),
                createLesson(7, "Устр. и эк. авт.", "25", 3),
                createLesson(8, "ФК и З", "с/з", 3),
                createLesson(9, "ФК и З", "с/з", 3)
            ),
            DayOfWeekEnum.WED to listOf(
                createLesson(1, "Обществоведение", "18", 3),
                createLesson(2, "ТО и рем. кол. тр.", "14", 3),
                createLesson(3, "Устр. агр. тех. об.", "1", 3),
                createLesson(5, "ОБЕД", "столовая", 3),
                createLesson(6, "Уст. сам. м. F", "13", 3),
                createLesson(7, "Уст. сам. м. F", "13", 3),
                createLesson(8, "Уст. агр. тех. и об.", "1", 3),
                createLesson(9, "Основы права", "18", 3)
            ),
            DayOfWeekEnum.THU to listOf(
                createLesson(1, "Устр. эксп. авто", "25", 3),
                createLesson(2, "Устр. эксп. авто", "25", 3),
                createLesson(3, "Устр. кол. трак.", "2", 3),
                createLesson(4, "Устр. кол. трак.", "2", 3),
                createLesson(5, "ОБЕД", "столовая", 3),
                createLesson(6, "Уст. сам. м.", "13", 3),
                createLesson(7, "Уст. сам. м.", "13", 3),
                createLesson(8, "Маш. и об. жн.", "1", 3),
                createLesson(9, "Маш. и об. жн.", "1", 3)
            ),
            DayOfWeekEnum.FRI to listOf(
                createLesson(1, "ТО и рем. к. тр. с/м", "14", 3),
                createLesson(2, "ТО и рем. к. тр. с/м", "14", 3),
                createLesson(3, "Уст. сам. м. К F", "13", 3),
                createLesson(4, "Уст. сам. м. К F", "13", 3),
                createLesson(5, "ОБЕД", "столовая", 3),
                createLesson(6, "Обществовед.", "6", 3),
                createLesson(7, "Обществовед.", "6", 3),
                createLesson(8, "ТО и рем. к. CDF", "14", 3),
                createLesson(9, "ФК и З", "с/з", 3)
            )
        ))

        // ГРУППА 15
        put("Группа 15", mapOf(
            DayOfWeekEnum.MON to listOf(
                createLesson(1, "Основы права", "14", 3),
                createLesson(2, "Основы права", "14", 3),
                createLesson(3, "Устр. сам. маш. кат. F", "15", 3),
                createLesson(4, "Устр. кол. трак.", "2", 3),
                createLesson(5, "ОБЕД", "столовая", 3),
                createLesson(6, "Устр. агр. тех. и об.", "1", 3),
                createLesson(7, "Обществоведение", "18", 3),
                createLesson(8, "Обществоведение", "18", 3),
                createLesson(9, "Первая пом. постр.", "16", 3)
            ),
            DayOfWeekEnum.TUE to listOf(
                createLesson(1, "Первая пом. постр.", "16", 3),
                createLesson(2, "Основы эконом.", "21", 3),
                createLesson(3, "Основы эконом.", "21", 3),
                createLesson(4, "ТО и рем. кол. тра.", "14", 3),
                createLesson(5, "ОБЕД", "столовая", 3),
                createLesson(6, "Устр. сам. маш. CD", "14", 3),
                createLesson(7, "Устр. сам. маш. CD", "14", 3),
                createLesson(8, "Устр. и эксп. авто", "14", 3),
                createLesson(9, "ФК и З", "с/з", 3)
            ),
            DayOfWeekEnum.WED to listOf(
                createLesson(2, "Тех. орг. мех. работ", "13", 3),
                createLesson(3, "Тех. орг. мех. работ", "13", 3),
                createLesson(5, "ОБЕД", "столовая", 3),
                createLesson(6, "Основы права", "18", 3),
                createLesson(7, "Основы права", "18", 3),
                createLesson(8, "ПДД", "7", 3),
                createLesson(9, "ПДД", "7", 3)
            ),
            DayOfWeekEnum.THU to listOf(
                createLesson(1, "ТО и р. кол. тр.", "14", 3),
                createLesson(2, "ТО и р. кол. тр.", "14", 3),
                createLesson(3, "Уст. сам. м. F", "13", 3),
                createLesson(4, "Уст. сам. м. F", "13", 3),
                createLesson(5, "ОБЕД", "столовая", 3),
                createLesson(6, "Устр. и эксп. авто", "14", 3),
                createLesson(7, "Устр. и эксп. авто", "14", 3),
                createLesson(8, "Устр. кол. трак.", "2", 3),
                createLesson(9, "Устр. кол. трак.", "2", 3)
            ),
            DayOfWeekEnum.FRI to listOf(
                createLesson(1, "Устр. и эксп. авто", "14", 3),
                createLesson(2, "Устр. и эксп. авто", "14", 3),
                createLesson(3, "ФК и З", "с/з", 3),
                createLesson(5, "ОБЕД", "столовая", 3),
                createLesson(6, "Устр. и эксп. авто", "14", 3),
                createLesson(7, "Устр. и эксп. авто", "14", 3),
                createLesson(9, "ТО и р. сам. к. CDF", "14", 3)
            )
        ))

        // ГРУППА 18
        put("Группа 18", mapOf(
            DayOfWeekEnum.MON to listOf(
                createLesson(1, "Устр. агр. тех. и об.", "1", 3),
                createLesson(2, "ОТ", "3", 3),
                createLesson(3, "Материаловед.", "21", 3),
                createLesson(5, "ОБЕД", "столовая", 3),
                createLesson(6, "Устр. сам. маш.", "25", 3),
                createLesson(7, "Основы эконом.", "17", 3),
                createLesson(8, "Соц. ориентиров.", "14", 3)
            ),
            DayOfWeekEnum.TUE to listOf(
                createLesson(1, "Устр. кол. трактор.", "2", 3),
                createLesson(2, "Дел. ком.", "18", 3),
                createLesson(3, "Устр. сам. маш. Ф", "25", 3),
                createLesson(5, "ОБЕД", "столовая", 3),
                createLesson(6, "Устр. сам. маш. Ф", "25", 3),
                createLesson(7, "ОТ", "3", 3),
                createLesson(8, "Соц. ориентиров.", "18", 3)
            ),
            DayOfWeekEnum.WED to listOf(
                createLesson(1, "ЗНиТ", "3", 3),
                createLesson(2, "Устр. агр. тех. и об.", "1", 3),
                createLesson(3, "Устр. агр. тех. и об.", "1", 3),
                createLesson(5, "ОБЕД", "столовая", 3),
                createLesson(6, "Устр. кол. трактор.", "2", 3),
                createLesson(7, "Устр. кол. трактор.", "2", 3),
                createLesson(8, "ФК и З", "с/з", 3)
            ),
            DayOfWeekEnum.THU to listOf(
                createLesson(1, "ФК и З", "с/з", 3),
                createLesson(2, "Устр. агр. тех. и об.", "1", 3),
                createLesson(3, "Материаловед.", "21", 3),
                createLesson(5, "ОБЕД", "столовая", 3),
                createLesson(6, "Пр. черчение", "32", 3),
                createLesson(7, "Устр. кол. трактор.", "2", 3),
                createLesson(8, "Устр. кол. трактор.", "2", 3)
            ),
            DayOfWeekEnum.FRI to listOf(
                createLesson(1, "ФК и З", "с/з", 3),
                createLesson(2, "Дел. ком.", "14", 3),
                createLesson(3, "Соц. ориентиров.", "14", 3),
                createLesson(5, "ОБЕД", "столовая", 3),
                createLesson(6, "Бел. яз. пр. лек.", "3", 3),
                createLesson(7, "ОТ", "3", 3),
                createLesson(8, "ЗНиТ", "3", 3)
            )
        ))
    }
}
