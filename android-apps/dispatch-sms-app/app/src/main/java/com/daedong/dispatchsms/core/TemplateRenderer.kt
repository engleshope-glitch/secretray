package com.daedong.dispatchsms.core

/**
 * 양식 본문의 자리표시자를 입력값으로 바꿉니다.
 *
 * 모르는 자리표시자는 그대로 두어, 사용자가 양식을 잘못 써도 미리보기에서 바로 알아챌 수 있게 합니다.
 * 값이 비어 있는 자리표시자는 빈 글자로 바뀌고, 그 때문에 생긴 빈 줄은 정리합니다.
 */
object TemplateRenderer {

    fun values(form: DispatchForm): Map<String, String> {
        val date = ArrivalFormat.parseDate(form.arrivalDate)
        val arrival = ArrivalFormat.display(
            arrivalText = form.arrivalText,
            date = form.arrivalDate,
            hour = form.arrivalHour,
            minute = form.arrivalMinute,
        )
        return linkedMapOf<String, String>(
            "{차량}" to form.vehicle.trim(),
            "{물건}" to form.cargo.trim(),
            "{도착지}" to form.address.trim(),
            "{도착시간}" to arrival,
            "{담당자}" to form.contactName.trim(),
            "{연락처}" to form.contactPhone.trim(),
            "{상차시간}" to form.loading.trim(),
            "{운임}" to form.payment.trim(),
            "{도착일}" to (date?.let { ArrivalFormat.formatDateLabel(it) } ?: ""),
            "{날짜}" to (date?.let { ArrivalFormat.monthDay(it) } ?: ""),
            "{요일}" to (date?.let { ArrivalFormat.weekdayKo(it) } ?: ""),
            "{오전오후}" to ArrivalFormat.ampm(form.arrivalHour),
            "{시}" to ArrivalFormat.hour12(form.arrivalHour).toString(),
            "{분}" to form.arrivalMinute.toString(),
        )
    }

    fun render(template: Template?, form: DispatchForm): String {
        if (template == null) return ""
        return apply(template.body, values(form))
    }

    fun apply(body: String, values: Map<String, String>): String {
        var out = body.replace("\r\n", "\n")
        for ((token, value) in values) {
            if (out.contains(token)) out = out.replace(token, value)
        }
        return tidy(out)
    }

    /** 줄 끝 공백을 지우고, 연속된 빈 줄은 한 줄로 줄입니다. 앞뒤 빈 줄은 없앱니다. */
    fun tidy(text: String): String {
        val lines = text.replace("\r\n", "\n").split("\n").map { it.trimEnd() }
        val sb = StringBuilder(text.length)
        var pendingBlank = false
        for (line in lines) {
            if (line.isEmpty()) {
                pendingBlank = sb.isNotEmpty() || pendingBlank
                continue
            }
            if (sb.isNotEmpty() && pendingBlank) sb.append('\n')
            pendingBlank = false
            sb.append(line).append('\n')
        }
        return sb.toString().trimEnd('\n')
    }
}
