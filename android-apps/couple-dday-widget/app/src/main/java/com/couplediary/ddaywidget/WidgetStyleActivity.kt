package com.couplediary.ddaywidget

import android.app.Activity
import android.app.AlertDialog
import android.graphics.PorterDuff
import android.os.Bundle
import android.util.TypedValue
import android.view.View
import android.widget.Button
import android.widget.ImageView
import android.widget.RadioGroup
import android.widget.SeekBar
import android.widget.TextView
import com.couplediary.ddaywidget.widget.CouplePrefs
import com.couplediary.ddaywidget.widget.DdayBackgroundKind
import com.couplediary.ddaywidget.widget.DdayColors
import com.couplediary.ddaywidget.widget.DdayItem
import com.couplediary.ddaywidget.widget.DdayStyle
import com.couplediary.ddaywidget.widget.DdayTinyWidgetProvider
import com.couplediary.ddaywidget.widget.DdayTone
import com.couplediary.ddaywidget.widget.DdayWidgetProvider
import com.couplediary.ddaywidget.widget.WidgetDates
import com.couplediary.ddaywidget.widget.WidgetDdayPlan
import com.couplediary.ddaywidget.widget.WidgetEnv
import com.couplediary.ddaywidget.widget.WidgetStyleControls
import com.couplediary.ddaywidget.widget.WidgetTextColor
import com.couplediary.ddaywidget.widget.WidgetTheme
import com.couplediary.ddaywidget.widget.WidgetTransparency

/**
 * **위젯 꾸미기 설정** (v1.0.1, 2026-12-25 `#2459` · `#2461` 피드백).
 *
 * 김진현님: "위젯 설정은 안되네" · "배경이나 이런걸 바꾸고싶은데 안되서"
 *  - [DdayStyle] 의 필드를 **빠짐없이** 노출한다:
 *    파스텔/심플 · 배경 투명도(0/50/100% 슬라이더) · **디데이 숫자 크기**(4단계) · **제목 크기**(4단계) ·
 *    테마(시스템/라이트/다크) · 글자색(자동/흰색/검정) · 표시할 D-day(기본, 자동/고르기).
 *    (v1.0.2 — `#2465` 피드백: 글자 크기를 숫자와 제목 **두 줄로 분리**.)
 *  - 바꾸는 즉시 [CouplePrefs.saveDdayStyle] 로 저장하고,
 *    [DdayWidgetProvider.updateAll] · [DdayTinyWidgetProvider.updateAll] 로 홈 화면 위젯(기본 · 1×1)을
 *    **곧바로 다시 그린다**. 위의 미리보기 카드도 같은 색·배경·글자 크기 계산([DdayColors])으로 바로 갱신한다.
 *  - `기본값 복원` 은 [DdayStyle.DEFAULT] 로 되돌리고 두 위젯을 다시 그린다.
 *  - 위젯별 D-day 선택([CouplePrefs.setDdayPick])은 그대로 두고, 여기서 고른 값은 `DdayStyle.pick` 으로
 *    아직 따로 고르지 않은 위젯에 적용된다.
 */
class WidgetStyleActivity : Activity() {

    private lateinit var prefs: CouplePrefs
    private var style: DdayStyle = DdayStyle.DEFAULT

    /** 설정을 화면에 다시 채우는 동안에는 선택 변경 이벤트로 저장하지 않는다. */
    private var binding = false

    private lateinit var previewRoot: View
    private lateinit var previewHeader: TextView
    private lateinit var previewHeroBg: ImageView
    private lateinit var previewEmoji: TextView
    private lateinit var previewTitle: TextView
    private lateinit var previewPillBg: ImageView
    private lateinit var previewCount: TextView
    private lateinit var previewDate: TextView

    private lateinit var pastelGroup: RadioGroup
    private lateinit var transparencySeek: SeekBar
    private lateinit var transparencyValue: TextView
    private lateinit var countFontGroup: RadioGroup
    private lateinit var titleFontGroup: RadioGroup
    private lateinit var themeGroup: RadioGroup
    private lateinit var textGroup: RadioGroup
    private lateinit var pickButton: Button
    private lateinit var resetButton: Button
    private lateinit var statusText: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_widget_style)

        prefs = CouplePrefs(this)
        style = prefs.ddayStyle()

        previewRoot = findViewById(R.id.style_preview_root)
        previewHeader = findViewById(R.id.style_preview_header)
        previewHeroBg = findViewById(R.id.style_preview_hero_bg)
        previewEmoji = findViewById(R.id.style_preview_emoji)
        previewTitle = findViewById(R.id.style_preview_title)
        previewPillBg = findViewById(R.id.style_preview_pill_bg)
        previewCount = findViewById(R.id.style_preview_count)
        previewDate = findViewById(R.id.style_preview_date)

        pastelGroup = findViewById(R.id.style_pastel_group)
        transparencySeek = findViewById(R.id.style_transparency_seek)
        transparencyValue = findViewById(R.id.style_transparency_value)
        countFontGroup = findViewById(R.id.style_count_font_group)
        titleFontGroup = findViewById(R.id.style_title_font_group)
        themeGroup = findViewById(R.id.style_theme_group)
        textGroup = findViewById(R.id.style_text_group)
        pickButton = findViewById(R.id.style_pick_button)
        resetButton = findViewById(R.id.style_reset_button)
        statusText = findViewById(R.id.style_status)

        transparencySeek.max = WidgetStyleControls.transparencySteps.size - 1

        pastelGroup.setOnCheckedChangeListener(groupListener(PASTEL_IDS) { s, step -> WidgetStyleControls.withPastel(s, step) })
        // v1.0.2 — 디데이 숫자 크기와 제목 크기를 따로 바꾼다(각각 즉시 저장·미리보기·위젯 반영).
        countFontGroup.setOnCheckedChangeListener(groupListener(COUNT_FONT_IDS) { s, step -> WidgetStyleControls.withCountFont(s, step) })
        titleFontGroup.setOnCheckedChangeListener(groupListener(TITLE_FONT_IDS) { s, step -> WidgetStyleControls.withTitleFont(s, step) })
        themeGroup.setOnCheckedChangeListener(groupListener(THEME_IDS) { s, step -> WidgetStyleControls.withTheme(s, step) })
        textGroup.setOnCheckedChangeListener(groupListener(TEXT_IDS) { s, step -> WidgetStyleControls.withTextColor(s, step) })

        transparencySeek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (!binding && fromUser) save(WidgetStyleControls.withTransparency(style, progress))
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit

            override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
        })

        pickButton.setOnClickListener { showPickDialog() }
        resetButton.setOnClickListener {
            save(WidgetStyleControls.reset(), getString(R.string.style_reset_message))
        }

        renderAll()
    }

    override fun onResume() {
        super.onResume()
        // 돌아왔을 때 저장된 값이 다르면 화면을 맞춘다(다른 곳에서 바뀐 경우).
        val latest = prefs.ddayStyle()
        if (latest != style) {
            style = latest
            renderAll()
        }
    }

    /* --------------------------------------------------------- 저장·반영 */

    /** 바뀐 모양을 즉시 저장하고 · 미리보기 갱신 · 두 위젯(기본 · 1×1)을 곧바로 다시 그린다. */
    private fun save(newStyle: DdayStyle, message: String? = null) {
        style = newStyle
        prefs.saveDdayStyle(style)
        val app = applicationContext
        DdayWidgetProvider.updateAll(app)
        DdayTinyWidgetProvider.updateAll(app)
        renderAll()
        statusText.text = message ?: getString(R.string.style_saved_message)
    }

    private fun groupListener(
        ids: IntArray,
        apply: (DdayStyle, Int) -> DdayStyle,
    ): RadioGroup.OnCheckedChangeListener = RadioGroup.OnCheckedChangeListener { _, checkedId ->
        if (!binding) {
            val step = ids.indexOf(checkedId)
            if (step >= 0) save(apply(style, step))
        }
    }

    /* --------------------------------------------------------- 화면 갱신 */

    /** 컨트롤·투명도 값·D-day 버튼·미리보기 카드를 지금 [style] 에 맞춰 다시 칠한다. */
    private fun renderAll() {
        binding = true
        pastelGroup.check(PASTEL_IDS[WidgetStyleControls.pastelStep(style)])
        countFontGroup.check(COUNT_FONT_IDS[WidgetStyleControls.countFontStep(style)])
        titleFontGroup.check(TITLE_FONT_IDS[WidgetStyleControls.titleFontStep(style)])
        themeGroup.check(THEME_IDS[WidgetStyleControls.themeStep(style)])
        textGroup.check(TEXT_IDS[WidgetStyleControls.textColorStep(style)])
        transparencySeek.progress = WidgetStyleControls.transparencyStep(style)
        binding = false

        transparencyValue.text = getString(
            R.string.style_transparency_value,
            style.transparency.label,
            style.transparency.caption,
        )
        pickButton.text = WidgetStyleControls.pickButtonLabel(
            style = style,
            choices = pickChoices(),
            autoLabel = getString(R.string.login_widget_pick_auto),
        )
        renderPreview()
    }

    /** 미니 미리보기 카드 — 실제 위젯과 같은 [DdayColors] 계산으로 배경·카드·알약·글자색·글자 크기를 칠한다. */
    private fun renderPreview() {
        val systemDark = WidgetEnv.systemDark(this)
        // 실제 위젯과 같은 규칙: `0% 완전 투명 + 테마 시스템 + 글자색 자동` 이면 배경화면 밝기를 본다.
        val probe = if (
            style.transparency == WidgetTransparency.CLEAR &&
            style.theme == WidgetTheme.SYSTEM &&
            style.textColor == WidgetTextColor.AUTO
        ) {
            WidgetEnv.wallpaperProbe(this)
        } else {
            null
        }
        val palette = DdayColors.resolve(style, systemDark, probe?.dark)
        val item = sampleItem()
        // v1.0.2 — 숫자(28sp)는 `countFont`, 제목·이모지·머리·날짜는 `titleFont` 배율로 따로 커지고 작아진다.
        val countScale = style.countFont.scale
        val titleScale = style.titleFont.scale

        previewRoot.setBackgroundResource(backgroundRes(palette.background(style)))
        previewHeader.setTextColor(palette.base.sub)
        previewHeader.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f * titleScale)

        previewEmoji.text = item.emoji
        previewEmoji.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f * titleScale)
        previewTitle.text = item.label
        previewTitle.setTextColor(palette.base.title)
        previewTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f * titleScale)

        previewCount.text = item.count
        previewCount.setTextColor(DdayColors.countColor(item.tone, palette))
        previewCount.setTextSize(TypedValue.COMPLEX_UNIT_SP, 28f * countScale)

        previewDate.text = dateLine(item)
        previewDate.setTextColor(palette.base.sub)
        previewDate.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f * titleScale)

        previewHeroBg.setColorFilter(palette.heroTone, PorterDuff.Mode.SRC_ATOP)
        previewHeroBg.imageAlpha = alphaOf(palette.heroAlpha)
        previewHeroBg.visibility = if (palette.drawsHero) View.VISIBLE else View.GONE

        previewPillBg.setColorFilter(palette.pillTone, PorterDuff.Mode.SRC_ATOP)
        previewPillBg.imageAlpha = alphaOf(palette.pillAlpha)
        previewPillBg.visibility = if (palette.drawsPill) View.VISIBLE else View.GONE
    }

    /* --------------------------------------------------------- 표시할 D-day */

    private fun pickChoices(): List<DdayItem> =
        WidgetDdayPlan.pickPlan(prefs.snapshot(), WidgetDates.today()).choices

    /** 기본 표시 D-day 고르기 — `자동` + 서버에서 받아 둔 D-day 목록. */
    private fun showPickDialog() {
        val choices = pickChoices()
        if (choices.isEmpty()) {
            AlertDialog.Builder(this)
                .setTitle(R.string.style_section_pick)
                .setMessage(R.string.style_pick_none)
                .setPositiveButton(android.R.string.ok, null)
                .show()
            return
        }
        val labels = ArrayList<String>()
        val auto = WidgetDdayPlan.sorted(choices).firstOrNull()
        labels += getString(R.string.login_widget_pick_auto) +
            (if (auto != null) " · " + WidgetDdayPlan.pickerLine(auto) else "")
        for (choice in choices) labels += WidgetDdayPlan.pickerLine(choice, choice.id == style.pick)

        AlertDialog.Builder(this)
            .setTitle(R.string.style_section_pick)
            .setItems(labels.toTypedArray()) { _, which ->
                val picked = if (which == 0) "" else choices.getOrNull(which - 1)?.id.orEmpty()
                save(style.copy(pick = picked), getString(R.string.style_pick_saved))
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    /* --------------------------------------------------------- 미리보기 값 */

    /** 미리보기에 띄울 D-day — 받아 둔 사본에서 고른/가까운 D-day 를 쓰고, 없으면 샘플. */
    private fun sampleItem(): DdayItem {
        val fromSnapshot = WidgetDdayPlan.items(prefs.snapshot(), WidgetDates.today(), style.pick, 1)
            .items.firstOrNull()
        if (fromSnapshot != null) return fromSnapshot
        return DdayItem(
            id = "preview",
            emoji = "🩷",
            label = "사귄 날",
            count = "D-22",
            days = 22L,
            tone = DdayTone.SOON,
            dateText = "2026.12.29",
            note = "매년",
            pinned = false,
            yearly = true,
        )
    }

    private fun dateLine(item: DdayItem): String = buildString {
        append(item.dateText)
        if (item.note.isNotEmpty()) append(" · ").append(item.note)
        if (item.tone == DdayTone.TODAY) append(" · 바로 오늘!")
    }

    private fun backgroundRes(kind: DdayBackgroundKind): Int = when (kind) {
        DdayBackgroundKind.CLEAR -> R.drawable.widget_bg_clear
        DdayBackgroundKind.PASTEL_LIGHT_SOLID -> R.drawable.widget_dday_bg_pastel_light_100
        DdayBackgroundKind.PASTEL_LIGHT_HALF -> R.drawable.widget_dday_bg_pastel_light_half
        DdayBackgroundKind.PASTEL_DARK_SOLID -> R.drawable.widget_dday_bg_pastel_dark_100
        DdayBackgroundKind.PASTEL_DARK_HALF -> R.drawable.widget_dday_bg_pastel_dark_half
        DdayBackgroundKind.LIGHT_SOLID -> R.drawable.widget_bg_light_100
        DdayBackgroundKind.LIGHT_HALF -> R.drawable.widget_bg_light_half
        DdayBackgroundKind.DARK_SOLID -> R.drawable.widget_bg_dark_100
        DdayBackgroundKind.DARK_HALF -> R.drawable.widget_bg_dark_half
    }

    /** 0..1 알파 → `ImageView.imageAlpha` 가 받는 0..255. */
    private fun alphaOf(value: Float): Int = (value.coerceIn(0f, 1f) * 255f + 0.5f).toInt()

    private companion object {
        val PASTEL_IDS = intArrayOf(R.id.style_pastel_on, R.id.style_pastel_off)
        val COUNT_FONT_IDS = intArrayOf(
            R.id.style_count_font_small,
            R.id.style_count_font_normal,
            R.id.style_count_font_large,
            R.id.style_count_font_xlarge,
        )
        val TITLE_FONT_IDS = intArrayOf(
            R.id.style_title_font_small,
            R.id.style_title_font_normal,
            R.id.style_title_font_large,
            R.id.style_title_font_xlarge,
        )
        val THEME_IDS = intArrayOf(R.id.style_theme_system, R.id.style_theme_light, R.id.style_theme_dark)
        val TEXT_IDS = intArrayOf(R.id.style_text_auto, R.id.style_text_white, R.id.style_text_black)
    }
}
