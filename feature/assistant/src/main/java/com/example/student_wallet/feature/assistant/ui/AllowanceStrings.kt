package com.example.student_wallet.feature.assistant.ui

import android.content.Context
import androidx.annotation.StringRes
import com.example.student_wallet.core.data.locale.AppLocaleManager
import com.example.student_wallet.core.domain.model.AppLanguage
import com.example.student_wallet.feature.assistant.R
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/**
 * Formats a budget plan's date range naturally in each of the 10 supported display languages.
 */
internal object LocalizedDateRangeFormatter {

    fun format(start: LocalDate, end: LocalDate, language: AppLanguage): String {
        val locale = language.toLocale()
        val sameYear = start.year == end.year
        val sameMonth = sameYear && start.monthValue == end.monthValue
        if (!sameYear) {
            val fmt = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale)
            return "${start.format(fmt)}–${end.format(fmt)}"
        }
        return when (language) {
            AppLanguage.VI, AppLanguage.SYSTEM -> if (sameMonth) {
                "${start.dayOfMonth}–${end.dayOfMonth} tháng ${start.monthValue}"
            } else {
                "${start.dayOfMonth}/${start.monthValue}–${end.dayOfMonth}/${end.monthValue}"
            }
            AppLanguage.EN -> {
                val monthFmt = DateTimeFormatter.ofPattern("MMMM", locale)
                if (sameMonth) {
                    "${start.format(monthFmt)} ${start.dayOfMonth}–${end.dayOfMonth}"
                } else {
                    "${start.format(monthFmt)} ${start.dayOfMonth}–${end.format(monthFmt)} ${end.dayOfMonth}"
                }
            }
            AppLanguage.JA -> if (sameMonth) {
                "${start.monthValue}月${start.dayOfMonth}日〜${end.dayOfMonth}日"
            } else {
                "${start.monthValue}月${start.dayOfMonth}日〜${end.monthValue}月${end.dayOfMonth}日"
            }
            AppLanguage.KO -> if (sameMonth) {
                "${start.monthValue}월 ${start.dayOfMonth}일~${end.dayOfMonth}일"
            } else {
                "${start.monthValue}월 ${start.dayOfMonth}일~${end.monthValue}월 ${end.dayOfMonth}일"
            }
            AppLanguage.ZH_CN -> if (sameMonth) {
                "${start.monthValue}月${start.dayOfMonth}日至${end.dayOfMonth}日"
            } else {
                "${start.monthValue}月${start.dayOfMonth}日至${end.monthValue}月${end.dayOfMonth}日"
            }
            AppLanguage.TH -> {
                val monthFmt = DateTimeFormatter.ofPattern("MMMM", locale)
                if (sameMonth) {
                    "${start.dayOfMonth}–${end.dayOfMonth} ${start.format(monthFmt)}"
                } else {
                    "${start.dayOfMonth} ${start.format(monthFmt)}–${end.dayOfMonth} ${end.format(monthFmt)}"
                }
            }
            AppLanguage.FR -> {
                val monthFmt = DateTimeFormatter.ofPattern("MMMM", locale)
                if (sameMonth) {
                    "${start.dayOfMonth}–${end.dayOfMonth} ${start.format(monthFmt)}"
                } else {
                    "${start.dayOfMonth} ${start.format(monthFmt)}–${end.dayOfMonth} ${end.format(monthFmt)}"
                }
            }
            AppLanguage.DE -> {
                val monthFmt = DateTimeFormatter.ofPattern("MMMM", locale)
                if (sameMonth) {
                    "${start.dayOfMonth}.–${end.dayOfMonth}. ${start.format(monthFmt)}"
                } else {
                    "${start.dayOfMonth}. ${start.format(monthFmt)}–${end.dayOfMonth}. ${end.format(monthFmt)}"
                }
            }
            AppLanguage.ES -> {
                val monthFmt = DateTimeFormatter.ofPattern("MMMM", locale)
                if (sameMonth) {
                    "${start.dayOfMonth}–${end.dayOfMonth} de ${start.format(monthFmt)}"
                } else {
                    "${start.dayOfMonth} de ${start.format(monthFmt)}–${end.dayOfMonth} de ${end.format(monthFmt)}"
                }
            }
            AppLanguage.PT -> {
                val monthFmt = DateTimeFormatter.ofPattern("MMMM", locale)
                if (sameMonth) {
                    "${start.dayOfMonth}–${end.dayOfMonth} de ${start.format(monthFmt)}"
                } else {
                    "${start.dayOfMonth} de ${start.format(monthFmt)}–${end.dayOfMonth} de ${end.format(monthFmt)}"
                }
            }
        }
    }
}

/**
 * Resolves resource-backed localized strings for after-bills daily allowance answers.
 */
interface AllowanceStrings {
    fun format(language: AppLanguage, @StringRes resId: Int, vararg args: Any): String
}

/**
 * Production Android implementation backed by `strings_assistant.xml` across all 10 locales.
 */
internal class AndroidAllowanceStrings(private val context: Context) : AllowanceStrings {
    override fun format(language: AppLanguage, @StringRes resId: Int, vararg args: Any): String {
        val localized = AppLocaleManager.wrapContext(context, language)
        return if (args.isEmpty()) {
            localized.resources.getString(resId)
        } else {
            localized.resources.getString(resId, *args)
        }
    }
}

/**
 * Pure-JVM fallback mirroring `values/strings_assistant.xml` (VI) and `values-en/strings_assistant.xml` (EN)
 * for JVM unit tests where Android `Resources` are unavailable.
 */
internal object DefaultAllowanceStrings : AllowanceStrings {
    override fun format(language: AppLanguage, @StringRes resId: Int, vararg args: Any): String {
        val locale = language.toLocale()
        val template = when (language) {
            AppLanguage.EN -> EN_TEMPLATES[resId]
            else -> VI_TEMPLATES[resId]
        } ?: error("Missing default allowance string for resId=$resId")
        return if (args.isEmpty()) template else String.format(locale, template, *args)
    }

    private val VI_TEMPLATES = mapOf(
        R.string.assistant_allowance_after_bills_dual to
            "Trong kỳ %1\$s, bạn có thể chi %2\$s mỗi ngày sau khi dành %3\$s cho tất cả các khoản định kỳ chưa ghi. Nếu chỉ tính các khoản chi đã ghi nhận, mức chi mỗi ngày là %4\$s. Chọn kỳ %1\$s trong Ngân sách để đối chiếu.",
        R.string.assistant_allowance_after_bills_overcommitted to
            "Trong kỳ %1\$s, mức chi mỗi ngày sau tất cả các khoản định kỳ chưa ghi là %2\$s vì các khoản định kỳ (%3\$s) vượt quá ngân sách khả dụng %4\$s. Nếu chỉ tính các khoản chi đã ghi nhận, mức chi mỗi ngày là %5\$s. Chọn kỳ %1\$s trong Ngân sách để đối chiếu.",
        R.string.assistant_allowance_after_bills_none_pending to
            "Trong kỳ %1\$s, không có khoản định kỳ nào chưa ghi nhận. Mức chi mỗi ngày của bạn là %2\$s. Chọn kỳ %1\$s trong Ngân sách để đối chiếu.",
        R.string.assistant_allowance_after_bills_none_pending_depleted to
            "Trong kỳ %1\$s, không có khoản định kỳ nào chưa ghi nhận. Ngân sách kỳ này đã dùng hết, nên mức chi mỗi ngày là %2\$s. Chọn kỳ %1\$s trong Ngân sách để đối chiếu.",
        R.string.assistant_allowance_after_bills_unavailable_with_period to
            "Trong kỳ %1\$s, mình không thể xác minh các khoản định kỳ. Mức chi mỗi ngày theo các khoản đã ghi nhận là %2\$s. Chọn kỳ %1\$s trong Ngân sách để đối chiếu.",
        R.string.assistant_allowance_after_bills_unavailable to
            "Mình không thể xác minh các khoản định kỳ. Mức chi mỗi ngày theo các khoản đã ghi nhận là %1\$s.",
        R.string.assistant_allowance_after_bills_no_budget to
            "Mình chưa có ngân sách khả dụng cho hôm nay.",
        R.string.assistant_allowance_after_bills_today_included to
            "Khoản chi hôm nay (%1\$s) đã được tính trong số này.",
        R.string.assistant_allowance_after_bills_error to
            "Mình chưa kiểm tra được mức chi mỗi ngày sau các khoản định kỳ lúc này. Bạn thử lại nhé.",
    )

    private val EN_TEMPLATES = mapOf(
        R.string.assistant_allowance_after_bills_dual to
            "For %1\$s, you have %2\$s per day after setting aside %3\$s for all unposted recurring bills. Based on recorded spending alone, your daily allowance is %4\$s per day. Select %1\$s in Budget to compare.",
        R.string.assistant_allowance_after_bills_overcommitted to
            "For %1\$s, you have %2\$s per day after all unposted recurring bills because %3\$s in recurring bills exceeds your available budget by %4\$s. Based on recorded spending alone, your daily allowance is %5\$s per day. Select %1\$s in Budget to compare.",
        R.string.assistant_allowance_after_bills_none_pending to
            "For %1\$s, there are no unposted recurring bills in this period. Your daily allowance is %2\$s per day. Select %1\$s in Budget to compare.",
        R.string.assistant_allowance_after_bills_none_pending_depleted to
            "For %1\$s, there are no unposted recurring bills in this period. Your budget for this period is already used up, so your daily allowance is %2\$s per day. Select %1\$s in Budget to compare.",
        R.string.assistant_allowance_after_bills_unavailable_with_period to
            "For %1\$s, I couldn't verify recurring bills. Your daily allowance based on recorded spending is %2\$s per day. Select %1\$s in Budget to compare.",
        R.string.assistant_allowance_after_bills_unavailable to
            "I couldn't verify recurring bills. Your daily allowance based on recorded spending is %1\$s per day.",
        R.string.assistant_allowance_after_bills_no_budget to
            "I don't have a usable budget for today.",
        R.string.assistant_allowance_after_bills_today_included to
            "Today's recorded spending (%1\$s) is already included.",
        R.string.assistant_allowance_after_bills_error to
            "I couldn't check your daily allowance after recurring bills right now. Please try again.",
    )
}
