// Copyright (c) 2026 ilyskyo
// SPDX-License-Identifier: MIT

package com.ilyskyo.blancall.ui.practice

import androidx.compose.animation.core.Animatable
import com.ilyskyo.blancall.ui.common.AnimatedOverlayPresence
import com.ilyskyo.blancall.ui.common.MotionFade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.ui.text.TextStyle
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import com.ilyskyo.blancall.ui.common.PressTier
import com.ilyskyo.blancall.ui.common.pressFeedback
import com.ilyskyo.blancall.ui.common.NavRailWidth
import com.ilyskyo.blancall.ui.common.LocalIsLargeScreen
import com.ilyskyo.blancall.ui.common.TwoPaneMinHeightDp
import com.ilyskyo.blancall.ui.common.TwoPaneMinWidthDp
import com.ilyskyo.blancall.ui.common.suppressAsPalmMisTouch
import com.ilyskyo.blancall.ui.common.DonationInviteRow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.ilyskyo.blancall.algorithm.AnswerChecker
import com.ilyskyo.blancall.algorithm.BlancallGenerator
import com.ilyskyo.blancall.algorithm.CrossTextReview
import com.ilyskyo.blancall.data.handwriting.HandwritingScript
import com.ilyskyo.blancall.ui.common.penTapToHandwriting
import com.ilyskyo.blancall.ui.handwriting.AnswerInputField
import com.ilyskyo.blancall.ui.handwriting.HandwritingAnswerSheet
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ilyskyo.blancall.ui.theme.AppPrefs
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import com.ilyskyo.blancall.ui.theme.SmoothRoundedCornerShape


@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SentenceClozeContent(
    blancall: BlancallGenerator.SentenceClozeResult?,
    userAnswers: Map<Int, String>,
    checkResults: Map<Int, AnswerChecker.CheckDetail>,
    isSubmitted: Boolean,
    hintChars: Map<Int, Char> = emptyMap(),
    /** 跨文复习：混合句序 → 每句来源（尺寸与 sentences 一致时逐句标注；非跨文为空表） */
    crossSourceInfo: List<CrossTextReview.SourceInfo> = emptyList(),
    weakHints: Int = 0,
    strongHints: Int = 0,
    coverage: com.ilyskyo.blancall.algorithm.PracticeCoverage? = null,
    analysis: String? = null,
    analysisLoading: Boolean = false,
    analysisError: Boolean = false,
    onRetryAnalysis: () -> Unit = {},
    onViewArticleData: (() -> Unit)? = null,
    onBlankFocus: (Int) -> Unit = {},
    onAnswerChange: (Int, String) -> Unit,
    /** 墨迹上报（错题回顾）：手写识别产生上屏内容时回调整次识别快照（blankIdx 已在内部绑定） */
    onInkCommitted: ((Int, List<List<Offset>>, Int, Int) -> Unit)? = null,
    /**
     * 是否在每个空位旁标出「这一空几个字」。
     * 它与「内容提示」是两件事：长度是**结构线索**（该背多长），内容提示才是答案线索。
     * 有人在背长句时只想要前者 —— 知道自己漏了两个字，但不想被喂字。
     */
    showBlankLength: Boolean = false,
    /**
     * 空内被挖去的标点是否照原样显示（「标点提示」开关）。
     * 长空可能横跨两个分句；不显示标点时，用户无从判断是一句还是两句。
     * 只露出标点与分段，不泄露任何要默写的字。
     */
    showPunctuationHints: Boolean = false
) {
    blancall?.let { result ->
        var currentBlankIndex by remember { mutableIntStateOf(0) }
        val blanks = result.blanks
        val totalBlanks = blanks.size
        // 切换策略/段落/自定义配置会重新生成 cloze，空数可能从 40 缩到 12。
        // currentBlankIndex 若保持 19，输入框会绑定到界面上不存在的空号：
        // 进度可 >100%、正文无回显、提交遍历不到。这里随总空数收敛。
        LaunchedEffect(totalBlanks) {
            currentBlankIndex = if (totalBlanks <= 0) 0
            else currentBlankIndex.coerceIn(0, totalBlanks - 1)
        }
        // 手写态下点挖空 → 弹出底部书写板（就地书写）。null = 未打开
        var sheetBlankIndex by remember { mutableStateOf<Int?>(null) }
        val handwritingMode by AppPrefs.handwritingInputEnabledFlow.collectAsStateWithLifecycle()
        // 进入/切换焦点即启动提示计时：满足无操作时长即提示，不受"是否输入过"影响
        LaunchedEffect(currentBlankIndex, isSubmitted) {
            if (!isSubmitted) onBlankFocus(currentBlankIndex)
        }
        // 预计算按句分组的空位映射，避免在 LazyColumn 每个 item 里重复 filter（O(sentences*blanks)）
        val blanksBySentence = remember(blanks) {
            blanks.groupBy { it.sentenceIndex }
                .mapValues { (_, list) -> list.sortedBy { it.startInSentence } }
        }
        // 跨文句源标注表：尺寸与句子数一致才启用（防止错标到错误的句子）
        val crossTags: List<CrossTextReview.SourceInfo>? = remember(crossSourceInfo, result) {
            crossSourceInfo.takeIf { it.size == result.sentences.size }
        }

        if (totalBlanks == 0) {
            LazyColumn {
                itemsIndexed(result.sentences, key = { idx, _ -> "s_$idx" }) { _, sentence ->
                    Text(sentence, style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.padding(vertical = 4.dp))
                }
            }
            return
        }

        // 双栏判据：宽度要**扣掉大屏侧边导航栏**，高度也要够。
        //
        // ① 不能直接用 screenWidthDp：大屏下左侧有 NavRail，屏幕宽度会高估一个导航栏的宽度，
        //    在 700dp 级别的折叠屏竖屏上会把两栏切得都过窄。
        // ② 必须同时看高度：手机横屏宽度常达标（900dp），但高度只有 400dp 左右，
        //    右栏「输入区 + 手写板(≥140dp) + 切换 + 上一空/下一空」约 280dp 会被挤出可视区，
        //    表现为「书写板看不见/点不到」。只看宽度是错的。
        val density = LocalDensity.current
        val containerSize = LocalWindowInfo.current.containerSize
        val screenWidthDp = with(density) { containerSize.width.toDp().value }
        val screenHeightDp = with(density) { containerSize.height.toDp().value }
        val contentWidthDp =
            screenWidthDp - (if (LocalIsLargeScreen) NavRailWidth.value else 0f)
        val isWide = contentWidthDp >= TwoPaneMinWidthDp && screenHeightDp >= TwoPaneMinHeightDp

        // 当前作答目标的文种：按**该空的标准答案**自动选模型
        // （含 CJK → 汉字模型；纯拉丁 → EMNIST 英语模型）。
        // 练习页是唯一知道答案的地方，所以判断必须在这里做，而不是在书写板内部猜。
        val currentScript = HandwritingScript.forAnswer(
            blanks.getOrNull(currentBlankIndex)?.originalText.orEmpty()
        )
        // 生僻字守卫：当前空「已输入内容之后的下一个期望字符」；
        // 该字不在识别字表（生僻字）时，手写面板会禁止自动上屏并引导键盘输入。
        val currentExpectedNext: Char? = blanks.getOrNull(currentBlankIndex)?.originalText
            ?.getOrNull((userAnswers[currentBlankIndex] ?: "").length)

        // 已切到双栏时收起「就地书写」弹层：右栏作答区是常驻的，
        // 弹层留着会盖住左侧原文（旋转到横屏 / 展开折叠屏时会遇到）。
        LaunchedEffect(isWide) {
            if (isWide) sheetBlankIndex = null
        }

        if (isWide && !isSubmitted) {
            // 平板：左侧内容 + 右侧输入
            Row(modifier = Modifier.fillMaxSize()) {
                LazyColumn(
                    modifier = Modifier.weight(1f).padding(end = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    itemsIndexed(result.sentences, key = { idx, _ -> "s_$idx" }) { sIdx, sentence ->
                        val sentenceBlanks = blanksBySentence[sIdx].orEmpty()
                        Column {
                        if (sentenceBlanks.isEmpty()) {
                            Text(sentence, style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onBackground,
                                modifier = Modifier.padding(vertical = 4.dp, horizontal = 4.dp))
                        } else {
                            FlowRow(modifier = Modifier.padding(vertical = 2.dp)) {
                                var lastPos = 0
                                for (blank in sentenceBlanks) {
                                    if (blank.startInSentence > lastPos) {
                                        Text(sentence.substring(lastPos, blank.startInSentence),
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onBackground)
                                    }
                                    SentenceBlankInline(
                                        blank = blank, isCurrent = blank.index == currentBlankIndex,
                                        answer = userAnswers[blank.index],
                                        checkResult = checkResults[blank.index],
                                        isSubmitted = isSubmitted,
                                        hintChar = hintChars[blank.index],
                                        lengthHint = if (showBlankLength && !isSubmitted)
                                            blank.originalText.length.takeIf { it > 0 } else null,
                                        showPunctuationHints = showPunctuationHints,
                                        onClick = {
                                            // 掌托守卫：手写时扶屏的手掌蹭到挖空，不应把书写板弹出来
                                            if (!suppressAsPalmMisTouch()) {
                                                currentBlankIndex = blank.index
                                                // 宽屏双栏下**不**弹底部书写板：右栏作答区本来就常驻，
                                                // 再叠一层弹层会盖住左侧原文 —— 而默写恰恰要一边看句子一边写。
                                                // 弹层只服务窄屏的「就地书写」。
                                            }
                                        }
                                    )
                                    lastPos = blank.endInSentence
                                }
                                if (lastPos < sentence.length) {
                                    Text(sentence.substring(lastPos), style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onBackground)
                                }
                            }
                        }
                        // 跨文句源标注（仅尺寸一致时启用）
                        crossTags?.getOrNull(sIdx)?.let { src ->
                            if (src.articleTitle.isNotBlank()) {
                                Text(
                                    "— ${src.articleTitle}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
                                    modifier = Modifier.padding(start = 4.dp, top = 1.dp)
                                )
                            }
                        }
                        }
                    }
                }

                VerticalDivider(modifier = Modifier.padding(horizontal = 8.dp))

                Column(
                    modifier = Modifier.weight(1f).padding(start = 8.dp),
                    verticalArrangement = Arrangement.Center
                ) {
                    AnswerInputField(
                        value = userAnswers[currentBlankIndex] ?: "",
                        onValueChange = { onAnswerChange(currentBlankIndex, it) },
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = stringResource(com.ilyskyo.blancall.R.string.practice_answer_placeholder),
                        hintChar = if (!isSubmitted) hintChars[currentBlankIndex] else null,
                        maxLines = 3,
                        minHeight = 74.dp,
                        expectedNextChar = currentExpectedNext,
                        // 英文默写的答案先验：剩余答案（容错匹配后整词提交）
                        expectedWord = blanks.getOrNull(currentBlankIndex)?.originalText
                            ?.drop((userAnswers[currentBlankIndex] ?: "").length)
                            ?.takeIf { it.isNotEmpty() },
                        script = currentScript
                    )
                    Spacer(Modifier.height(4.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        TextButton(
                            onClick = { if (currentBlankIndex > 0) currentBlankIndex-- },
                            enabled = currentBlankIndex > 0
                        ) { Text(stringResource(com.ilyskyo.blancall.R.string.practice_previous)) }
                        TextButton(
                            onClick = { if (currentBlankIndex < totalBlanks - 1) currentBlankIndex++ },
                            enabled = currentBlankIndex < totalBlanks - 1
                        ) { Text(stringResource(com.ilyskyo.blancall.R.string.practice_next)) }
                    }
                }
            }
        } else {
            // 手机或已提交：上下布局
            Column(modifier = Modifier.fillMaxSize()) {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    // 提交后顶部展示评分卡
                    if (isSubmitted) {
                        item(key = "score") {
                            BlancallScoreCard(
                                checkResults = checkResults,
                                onViewArticleData = onViewArticleData,
                                weakHints = weakHints,
                                strongHints = strongHints,
                                coverage = coverage,
                            )
                        }
                        item(key = "analysis") {
                            TrainingAnalysisCard(analysisLoading, analysis, analysisError, onRetryAnalysis)
                        }
                        // 交卷后的赞赏入口：刚看到分数，注意力已经落在结果上，
                        // 所以只放一行无强调的文字（形态与门控理由见 ui/common/DonationInvite.kt）。
                        item(key = "donation_invite") { DonationInviteRow(slot = "score_card") }
                    }
                    itemsIndexed(result.sentences, key = { idx, _ -> "s_$idx" }) { sIdx, sentence ->
                        val sentenceBlanks = blanksBySentence[sIdx].orEmpty()
                        Column {
                        if (sentenceBlanks.isEmpty()) {
                            Text(sentence, style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onBackground,
                                modifier = Modifier.padding(vertical = 4.dp, horizontal = 4.dp))
                        } else {
                            FlowRow(modifier = Modifier.padding(vertical = 2.dp)) {
                                var lastPos = 0
                                for (blank in sentenceBlanks) {
                                    if (blank.startInSentence > lastPos) {
                                        Text(sentence.substring(lastPos, blank.startInSentence),
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onBackground)
                                    }
                                    SentenceBlankInline(
                                        blank = blank, isCurrent = blank.index == currentBlankIndex,
                                        answer = userAnswers[blank.index],
                                        checkResult = checkResults[blank.index],
                                        isSubmitted = isSubmitted,
                                        hintChar = hintChars[blank.index],
                                        lengthHint = if (showBlankLength && !isSubmitted)
                                            blank.originalText.length.takeIf { it > 0 } else null,
                                        showPunctuationHints = showPunctuationHints,
                                        // 笔点即书写：笔尖落在挖空上直接弹书写板，不用先手动切模式
                                        onPenTap = {
                                            currentBlankIndex = blank.index
                                            sheetBlankIndex = blank.index
                                        },
                                        onClick = {
                                            // 掌托守卫：手写时扶屏的手掌蹭到挖空，不应把书写板弹出来
                                            if (!suppressAsPalmMisTouch()) {
                                                currentBlankIndex = blank.index
                                                if (handwritingMode) sheetBlankIndex = blank.index
                                            }
                                        }
                                    )
                                    lastPos = blank.endInSentence
                                }
                                if (lastPos < sentence.length) {
                                    Text(sentence.substring(lastPos), style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onBackground)
                                }
                            }
                        }
                        // 跨文句源标注（仅尺寸一致时启用）
                        crossTags?.getOrNull(sIdx)?.let { src ->
                            if (src.articleTitle.isNotBlank()) {
                                Text(
                                    "— ${src.articleTitle}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
                                    modifier = Modifier.padding(start = 4.dp, top = 1.dp)
                                )
                            }
                        }
                        }
                    }
                }

                if (!isSubmitted) {
                    HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                    AnswerInputField(
                        value = userAnswers[currentBlankIndex] ?: "",
                        onValueChange = { onAnswerChange(currentBlankIndex, it) },
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = stringResource(com.ilyskyo.blancall.R.string.practice_answer_placeholder),
                        hintChar = if (!isSubmitted) hintChars[currentBlankIndex] else null,
                        maxLines = 3,
                        minHeight = 74.dp,
                        expectedNextChar = currentExpectedNext,
                        // 英文默写的答案先验：剩余答案（同上）
                        expectedWord = blanks.getOrNull(currentBlankIndex)?.originalText
                            ?.drop((userAnswers[currentBlankIndex] ?: "").length)
                            ?.takeIf { it.isNotEmpty() },
                        script = currentScript,
                        // 墨迹上报（错题回顾）：该空的手写被消费时按当前空 index 上报
                        onInkCommitted = { s, w, h ->
                            onInkCommitted?.invoke(currentBlankIndex, s, w, h)
                        },
                        // 笔点作答区同样直接进书写（临时行为，不改「默认输入方式」）
                        onPenTap = { sheetBlankIndex = currentBlankIndex }
                    )
                    Spacer(Modifier.height(4.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        TextButton(
                            onClick = { if (currentBlankIndex > 0) currentBlankIndex-- },
                            enabled = currentBlankIndex > 0
                        ) { Text(stringResource(com.ilyskyo.blancall.R.string.practice_previous)) }
                        TextButton(
                            onClick = { if (currentBlankIndex < totalBlanks - 1) currentBlankIndex++ },
                            enabled = currentBlankIndex < totalBlanks - 1
                        ) { Text(stringResource(com.ilyskyo.blancall.R.string.practice_next)) }
                    }
                }
            }
        }

        // ── 就地书写面板：手写态下点击某个挖空后弹出 ──
        AnimatedOverlayPresence(target = sheetBlankIndex.takeIf { !isSubmitted }) { sheetIdx ->
            HandwritingAnswerSheet(
                answer = userAnswers[sheetIdx] ?: "",
                hintChar = hintChars[sheetIdx],
                blankLabel = stringResource(com.ilyskyo.blancall.R.string.blank_label, sheetIdx + 1),
                onAnswerChange = { onAnswerChange(sheetIdx, it) },
                onDismissRequest = { sheetBlankIndex = null },
                // 弹层是为**这个空**服务的，文种按这个空的答案选（可能当前焦点已不是它）
                script = HandwritingScript.forAnswer(
                    blanks.getOrNull(sheetIdx)?.originalText.orEmpty()
                ),
                // 生僻字守卫：同样按「这个空」的进度给下一个期望字符
                expectedNextChar = blanks.getOrNull(sheetIdx)?.originalText
                    ?.getOrNull((userAnswers[sheetIdx] ?: "").length),
                // 英文默写的答案先验：同样按「这个空」的进度给剩余答案
                expectedWord = blanks.getOrNull(sheetIdx)?.originalText
                    ?.drop((userAnswers[sheetIdx] ?: "").length)
                    ?.takeIf { it.isNotEmpty() },
                // 墨迹上报（错题回顾）：弹层是「这个空」的书写区，按 sheetIdx 绑定上报
                onInkCommitted = { s, w, h -> onInkCommitted?.invoke(sheetIdx, s, w, h) }
            )
        }
    }
}


/** 句内挖空标记（内联版）：[N] + 横线/答案，不占满行宽，可自然跟随文字流 */
@Composable
internal fun SentenceBlankInline(
    blank: BlancallGenerator.SentenceBlankInfo,
    isCurrent: Boolean,
    answer: String?,
    checkResult: AnswerChecker.CheckDetail?,
    isSubmitted: Boolean,
    hintChar: Char? = null,
    /** 这一空有几个字（null = 不显示）。只作为长度线索，不泄露任何字。 */
    lengthHint: Int? = null,
    /** 空内被挖去的标点是否照原样显示（见 SentenceClozeContent 的同名参数） */
    showPunctuationHints: Boolean = false,
    /**
     * 笔点该挖空时的动作（手机布局下弹底部书写板）。
     * 平板双栏不传：右栏本就是常驻作答区，弹层会盖住左侧原文，而默写要一边看句子一边写。
     */
    onPenTap: (() -> Unit)? = null,
    onClick: () -> Unit
) {
    // 句中挖空：它是嵌在行文里的一格，缩放会让整句跟着晃 ——
    // 用 PressTier.Plain（只压暗），涟漪关掉、焦点/悬停由 pressFeedback 补。
    val blankSrc = remember { MutableInteractionSource() }
    Row(
        modifier = Modifier
            .pressFeedback(blankSrc, PressTier.Plain)
            // ⚠️ clip 必须放在 background 与 clickable **之前**，一次解决两件事：
            // ① 「当前挖空」的选中底色变成圆角（原来是与圆角按键不一致的直角灰块）；
            // ② clickable 的按压/悬停指示器被裁成圆角 —— 指示器绘制在该节点边界内，
            //    链上若不先 clip，圆角控件上就会浮出一个直角矩形（真机复现过）。
            .clip(SmoothRoundedCornerShape(6.dp))
            .then(
                if (isCurrent && !isSubmitted)
                    Modifier.background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.3f))
                else Modifier
            )
            // 笔点即书写：笔尖落在挖空上 → 弹书写板；手指点仍走下面的 clickable
            .penTapToHandwriting(enabled = onPenTap != null && !isSubmitted) { onPenTap?.invoke() }
            .clickable(
                interactionSource = blankSrc,
                indication = null,
                enabled = !isSubmitted
            ) { onClick() }
            .padding(vertical = 2.dp, horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Surface(
            shape = MaterialTheme.shapes.extraSmall,
            color = if (isCurrent) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.surfaceVariant
        ) {
            Text(
                "[${blank.index + 1}]",
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp),
                style = MaterialTheme.typography.labelSmall,
                color = if (isCurrent) MaterialTheme.colorScheme.onPrimary
                else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.width(4.dp))
        // 字数提示：紧贴序号，用最弱的一级文字 —— 它回答"要背多少"，不该比句子本身显眼
        if (!isSubmitted && lengthHint != null) {
            Text(
                pluralStringResource(
                    com.ilyskyo.blancall.R.plurals.hint_length_badge,
                    lengthHint, lengthHint
                ),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
            )
            Spacer(Modifier.width(4.dp))
        }

        if (isSubmitted && checkResult != null) {
            // 提交后：紧凑显示答案与批改 + 相似度
            val userText = answer?.takeIf { it.isNotBlank() }
                ?: stringResource(com.ilyskyo.blancall.R.string.not_filled)
            val isCorrect = checkResult.result == AnswerChecker.Result.CORRECT
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    userText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (isCorrect) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.error
                )
                if (!isCorrect) {
                    Text(
                        " → ${checkResult.correctAnswer}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                // 逐空错因：句子模式是默认入口，答错后不能只给「你写的 → 应该是」——
                // 漏填 / 多填 / 顺序错 / 形近需要不同的复习动作，和字词模式同一套标签。
                if (!isCorrect) {
                    Spacer(Modifier.width(4.dp))
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.6f),
                        shape = MaterialTheme.shapes.extraSmall
                    ) {
                        Text(
                            sentenceErrorLabel(checkResult.result),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(horizontal = 3.dp, vertical = 1.dp)
                        )
                    }
                }
                // 相似度标签（与反向默写统一口径，正确时为100%不重复显示）
                if (!isCorrect && checkResult.similarity > 0f) {
                    Spacer(Modifier.width(4.dp))
                    Surface(
                        color = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.15f),
                        shape = MaterialTheme.shapes.extraSmall
                    ) {
                        Text(
                            "${(checkResult.similarity * 100).toInt()}%",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier.padding(horizontal = 3.dp, vertical = 1.dp)
                        )
                    }
                }
            }
        } else if (!answer.isNullOrBlank()) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text(answer, style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary)
                // 弱提示下一字：显示在空内已填文字之后（淡显）
                HintGhost(if (isSubmitted) null else hintChar)
            }
        } else {
            Row(verticalAlignment = Alignment.Bottom) {
                // 标点提示：把空内被挖去的标点还原成「＿＿，＿＿」这样的骨架。
                // 空内没有标点时保持原来的占位外观，开关不会无端改变空位宽度。
                val placeholder = if (showPunctuationHints &&
                    BlancallGenerator.hasBlankedPunctuation(blank.originalText)
                ) {
                    BlancallGenerator.punctuationSkeleton(blank.originalText)
                } else "＿＿＿＿"
                Text(placeholder,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                HintGhost(if (isSubmitted) null else hintChar)
            }
        }
    }
}


/** 句子模式的逐空错因标签（与字词模式同一套文案）。 */
@Composable
private fun sentenceErrorLabel(result: AnswerChecker.Result): String = stringResource(
    when (result) {
        AnswerChecker.Result.TYPO -> com.ilyskyo.blancall.R.string.mistake_bar_typo
        AnswerChecker.Result.GLYPH_CONFUSED -> com.ilyskyo.blancall.R.string.mistake_bar_glyph
        AnswerChecker.Result.MISSING -> com.ilyskyo.blancall.R.string.mistake_bar_missing
        AnswerChecker.Result.EXTRA -> com.ilyskyo.blancall.R.string.mistake_bar_extra
        AnswerChecker.Result.WRONG_ORDER -> com.ilyskyo.blancall.R.string.mistake_bar_order
        else -> com.ilyskyo.blancall.R.string.mistake_bar_incorrect
    }
)

/** 淡显提示字（弱提示）：5s 淡入到浅灰。用于输入框内部 overlay 与句内空位。 */
@Composable
internal fun HintGhost(
    hintChar: Char?,
    modifier: Modifier = Modifier,
    show: Boolean = true,
    /** 字号随宿主走：输入框内用 bodyMedium，弹层答案回显用 titleMedium（否则提示字会比答案小一号）。 */
    textStyle: TextStyle = MaterialTheme.typography.bodyMedium
) {
    val alpha = remember(hintChar, show) { Animatable(0f) }
    LaunchedEffect(hintChar, show) {
        if (hintChar != null && show) alpha.animateTo(0.38f, animationSpec = MotionFade.number(MotionFade.hintLinger))
        else alpha.snapTo(0f)
    }
    if (hintChar != null && alpha.value > 0.01f) {
        Text(
            hintChar.toString(),
            style = textStyle,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = alpha.value),
            modifier = modifier
        )
    }
}


/**
 * 带弱提示字的输入框（与 OutlinedTextField 同外观）。
 * 用 BasicTextField 的 decorationBox 把提示字放在已输入文字之后（紧跟光标位），
 * 而非输入框右端 overlay，满足"提示字紧贴已输入文字"的体验。
 *
 * [bottomTrailing]：附件控件（如「手写/键盘」切换按钮），渲染在输入框**内部的
 * 右下角**（独立一行、靠右对齐）；null 时保持与旧版完全一致的布局与高度。
 */
@Composable
internal fun HintOutlinedField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    hintChar: Char? = null,
    enabled: Boolean = true,
    isError: Boolean = false,
    singleLine: Boolean = false,
    maxLines: Int = Int.MAX_VALUE,
    minHeight: Dp = 56.dp,
    textStyle: TextStyle = MaterialTheme.typography.bodyLarge,
    imeAction: ImeAction = ImeAction.Default,
    bottomTrailing: (@Composable () -> Unit)? = null
) {
    Surface(
        modifier = modifier,
        shape = SmoothRoundedCornerShape(10.dp),
        color = if (isError) MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.4f)
        else MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            1.dp,
            if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.outline
        )
    ) {
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            enabled = enabled,
            modifier = Modifier.fillMaxWidth(),
            textStyle = textStyle.copy(color = MaterialTheme.colorScheme.onSurface),
            singleLine = singleLine,
            maxLines = maxLines,
            keyboardOptions = KeyboardOptions(imeAction = imeAction),
            decorationBox = { innerTextField ->
                Column(modifier = Modifier.heightIn(min = minHeight)) {
                    Row(
                        modifier = Modifier
                            .padding(start = 16.dp, top = 14.dp, end = 16.dp)
                            .padding(bottom = if (bottomTrailing != null) 4.dp else 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(modifier = Modifier.weight(1f, fill = false)) {
                            if (value.isEmpty()) {
                                Text(
                                    placeholder,
                                    style = textStyle.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
                                )
                            }
                            innerTextField()
                        }
                        // 提示字紧跟已输入文字（与 inner 同一行）；动画常驻，仅由 show 控制淡入
                        HintGhost(
                            hintChar,
                            show = hintChar != null,
                            modifier = Modifier.padding(start = 4.dp)
                        )
                    }
                    if (bottomTrailing != null) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(end = 10.dp)
                                .padding(bottom = 8.dp),
                            horizontalArrangement = Arrangement.End
                        ) {
                            bottomTrailing()
                        }
                    }
                }
            }
        )
    }
}
