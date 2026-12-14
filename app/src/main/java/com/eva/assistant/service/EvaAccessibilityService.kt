package com.eva.assistant.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.graphics.Path
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.eva.assistant.core.ai.AccessibilityCommand
import com.eva.assistant.core.ai.AccessibilityTask
import com.eva.assistant.core.ai.EvaAccessibilityBridge
import com.eva.assistant.core.ai.ScreenKey
import com.eva.assistant.core.ai.ScreenPlanProgress
import com.eva.assistant.core.ai.ScreenStep
import com.eva.assistant.core.ai.ScrollDirection
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Locale

class EvaAccessibilityService : AccessibilityService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var lastAutoSkipMs = 0L
    private var planJob: Job? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        EvaAccessibilityBridge.attach { task ->
            handleTask(task)
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val pkg = event?.packageName?.toString() ?: return
        if (planJob?.isActive == true) return
        if (pkg == "com.google.android.youtube") {
            val now = System.currentTimeMillis()
            if (now - lastAutoSkipMs > 2500L) {
                val root = rootInActiveWindow ?: return
                val skipNode = findSkipAdNode(root)
                if (skipNode != null) {
                    lastAutoSkipMs = now
                    clickNodeOrParent(skipNode)
                }
            }
        }
    }

    override fun onInterrupt() {
        // Temporary system interruption must NOT detach the bridge (the service stays connected).
        planJob?.cancel()
    }

    override fun onDestroy() {
        planJob?.cancel()
        EvaAccessibilityBridge.detach()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun handleTask(task: AccessibilityTask): Boolean {
        return when (task) {
            is AccessibilityTask.Global -> handleGlobalCommand(task.command)
            is AccessibilityTask.SkipAd -> {
                val root = rootInActiveWindow ?: return false
                val node = findSkipAdNode(root) ?: return false
                clickNodeOrParent(node)
            }
            is AccessibilityTask.TapText -> {
                val root = rootInActiveWindow ?: return false
                val node = findNodeByText(root, task.targetText) ?: return false
                clickNodeOrParent(node)
            }
            is AccessibilityTask.PlayYouTube -> {
                serviceScope.launch { executePlayYouTube(task.query) }
                true
            }
            is AccessibilityTask.CloseApp -> {
                serviceScope.launch { executeCloseAppInRecents(task.appName) }
                true
            }
            is AccessibilityTask.RunPlan -> startPlan(task.goal, task.steps)
            is AccessibilityTask.CaptureScreen -> {
                val text = readScreenText(task.maxChars)
                EvaAccessibilityBridge.publishScreenText(text)
                true
            }
            is AccessibilityTask.TypeText -> {
                serviceScope.launch { typeTextIntoFocusedField(task.text, task.intoHint) }
                true
            }
            is AccessibilityTask.DraftWhatsApp -> {
                serviceScope.launch { executeWhatsAppDraft(task.recipient, task.message) }
                true
            }
        }
    }

    private fun handleGlobalCommand(command: AccessibilityCommand): Boolean {
        return when (command) {
            AccessibilityCommand.GO_BACK -> performGlobalAction(GLOBAL_ACTION_BACK)
            AccessibilityCommand.GO_HOME -> performGlobalAction(GLOBAL_ACTION_HOME)
            AccessibilityCommand.OPEN_RECENTS -> performGlobalAction(GLOBAL_ACTION_RECENTS)
            AccessibilityCommand.SCROLL_DOWN -> swipeVertical(fromFraction = 0.72f, toFraction = 0.28f)
            AccessibilityCommand.SCROLL_UP -> swipeVertical(fromFraction = 0.28f, toFraction = 0.72f)
        }
    }

    // =====================================================================
    // Multi-step screen agent ("open Chrome -> open site -> search -> read")
    // =====================================================================

    private fun startPlan(goal: String, steps: List<ScreenStep>): Boolean {
        if (steps.isEmpty()) return false
        if (planJob?.isActive == true) return false
        planJob = serviceScope.launch {
            executePlan(goal, steps)
        }
        return true
    }

    private suspend fun executePlan(goal: String, steps: List<ScreenStep>) {
        publishProgress(goal, 0, steps.size, "Starting", finished = false, success = true)
        for ((index, step) in steps.withIndex()) {
            if (!serviceScope.isActive) return
            publishProgress(goal, index, steps.size, step.describe(), finished = false, success = true)
            val ok = runCatching { runStep(step) }.getOrDefault(false)
            delay(250L)
            EvaAccessibilityBridge.publishScreenText(readScreenText(3_000))
            if (!ok) {
                publishProgress(
                    goal,
                    index,
                    steps.size,
                    "Stopped at: ${step.describe()}",
                    finished = true,
                    success = false
                )
                return
            }
        }
        publishProgress(goal, steps.size, steps.size, "Done", finished = true, success = true)
    }

    private fun publishProgress(
        goal: String,
        index: Int,
        total: Int,
        description: String,
        finished: Boolean,
        success: Boolean
    ) {
        EvaAccessibilityBridge.publishProgress(
            ScreenPlanProgress(
                goal = goal,
                stepIndex = index,
                stepCount = total,
                description = description,
                finished = finished,
                success = success
            )
        )
    }

    private suspend fun runStep(step: ScreenStep): Boolean = when (step) {
        is ScreenStep.OpenApp -> {
            val opened = openAppForPlan(step.appName, step.packageHint)
            if (opened) delay(1_100L)
            opened
        }

        is ScreenStep.OpenUrl -> {
            val opened = openUrlForPlan(step.url, step.browserPackage)
            if (opened) delay(1_200L)
            opened
        }

        is ScreenStep.WaitForText -> waitForText(step.text, step.timeoutMs)

        is ScreenStep.TapText -> tapTextWhenVisible(step.text, step.exact, step.timeoutMs)

        is ScreenStep.TypeText -> typeTextIntoFocusedField(step.text, step.intoHint)

        is ScreenStep.PressKey -> pressKey(step.action)

        is ScreenStep.Scroll -> {
            repeat(step.times.coerceIn(1, 5)) {
                val ok = when (step.direction) {
                    ScrollDirection.DOWN -> swipeVertical(0.75f, 0.30f)
                    ScrollDirection.UP -> swipeVertical(0.30f, 0.75f)
                }
                if (!ok) return false
                delay(300L)
            }
            true
        }

        is ScreenStep.Wait -> {
            delay(step.millis.coerceIn(0L, 8_000L))
            true
        }

        ScreenStep.GoHome -> performGlobalAction(GLOBAL_ACTION_HOME)
    }

    private fun openAppForPlan(appName: String, packageHint: String?): Boolean {
        val normalized = appName.lowercase(Locale.ROOT).trim()
        val known = mapOf(
            "chrome" to "com.android.chrome",
            "google chrome" to "com.android.chrome",
            "youtube" to "com.google.android.youtube",
            "whatsapp" to "com.whatsapp",
            "amazon" to "in.amazon.mShop.android.shopping",
            "flipkart" to "com.flipkart.android",
            "bookmyshow" to "com.bt.bms",
            "book my show" to "com.bt.bms",
            "maps" to "com.google.android.apps.maps",
            "google maps" to "com.google.android.apps.maps",
            "settings" to "com.android.settings",
            "clock" to "com.google.android.deskclock"
        )
        val pkg = packageHint ?: known[normalized]
        if (pkg != null) {
            packageManager.getLaunchIntentForPackage(pkg)?.let {
                it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                return runCatching { startActivity(it) }.isSuccess
            }
        }
        val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val compact = normalized.replace(" ", "")
        packageManager.queryIntentActivities(launcherIntent, 0).firstOrNull {
            val label = it.loadLabel(packageManager).toString()
            label.equals(appName, ignoreCase = true) ||
                label.replace(" ", "").contains(compact, ignoreCase = true)
        }?.let { info ->
            packageManager.getLaunchIntentForPackage(info.activityInfo.packageName)?.let {
                it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                return runCatching { startActivity(it) }.isSuccess
            }
        }
        return false
    }

    private fun openUrlForPlan(url: String, browserPackage: String?): Boolean {
        val uri = Uri.parse(url)
        val attempts = buildList {
            if (!browserPackage.isNullOrBlank()) {
                add(Intent(Intent.ACTION_VIEW, uri).setPackage(browserPackage))
            }
            add(Intent(Intent.ACTION_VIEW, uri))
        }
        for (base in attempts) {
            val intent = Intent(base).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
            if (runCatching { startActivity(intent) }.isSuccess) return true
        }
        return false
    }

    private suspend fun waitForText(text: String, timeoutMs: Long): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs.coerceIn(500L, 15_000L)
        while (System.currentTimeMillis() < deadline) {
            if (screenContains(text)) return true
            delay(250L)
        }
        return false
    }

    private suspend fun tapTextWhenVisible(text: String, exact: Boolean, timeoutMs: Long): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs.coerceIn(500L, 15_000L)
        while (System.currentTimeMillis() < deadline) {
            val root = rootInActiveWindow
            if (root != null) {
                val node = if (exact) findNodeByExactText(root, text) else findNodeByText(root, text)
                if (node != null && clickNodeOrParent(node)) return true
            }
            delay(300L)
        }
        return false
    }

    private suspend fun typeTextIntoFocusedField(text: String, intoHint: String?): Boolean {
        repeat(4) { attempt ->
            val root = rootInActiveWindow ?: return@repeat
            var target = findFocusedEditable(root) ?: findEditable(root)
            if (target == null && !intoHint.isNullOrBlank()) {
                findNodeByText(root, intoHint)?.let { clickNodeOrParent(it) }
                delay(450L)
                target = findEditable(rootInActiveWindow ?: root)
            }
            if (target == null) {
                // Last resort: tap a visible search affordance, then look again.
                val searchAffordance = findNodeByText(root, "search")
                    ?: findNodeByDescriptionContains(root, "search")
                if (searchAffordance != null) {
                    clickNodeOrParent(searchAffordance)
                    delay(500L)
                    target = findEditable(rootInActiveWindow ?: root)
                }
            }
            if (target != null) {
                val args = Bundle().apply {
                    putCharSequence(
                        AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,
                        text
                    )
                }
                target.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
                val set = target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
                if (set) return true
            }
            delay(500L * (attempt + 1))
        }
        return false
    }

    private fun pressKey(key: ScreenKey): Boolean {
        when (key) {
            ScreenKey.BACK -> return performGlobalAction(GLOBAL_ACTION_BACK)
            ScreenKey.HOME -> return performGlobalAction(GLOBAL_ACTION_HOME)
            ScreenKey.RECENTS -> return performGlobalAction(GLOBAL_ACTION_RECENTS)
            ScreenKey.ENTER -> {
                val root = rootInActiveWindow ?: return false
                val target = findFocusedEditable(root) ?: findEditable(root) ?: return false
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    val handled = target.performAction(
                        AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id
                    )
                    if (handled) return true
                }
                return target.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            }
        }
    }

    private fun screenContains(text: String): Boolean {
        if (text.isBlank()) return false
        val needle = text.lowercase(Locale.ROOT)
        val root = rootInActiveWindow ?: return false
        return findNodeMatchingPredicate(root) { node ->
            nodeText(node).lowercase(Locale.ROOT).contains(needle)
        } != null
    }

    /**
     * Flattens the current window into a bounded, deduplicated text snapshot.
     * Used by the planner to verify progress and to answer "what's on my screen".
     */
    private fun readScreenText(maxChars: Int): String {
        val root = rootInActiveWindow ?: return ""
        val collected = LinkedHashSet<String>()
        collectTexts(root, collected, depth = 0, maxChars = maxChars.coerceIn(200, 8_000))
        return collected.joinToString(" | ").take(maxChars.coerceIn(200, 8_000))
    }

    private fun collectTexts(
        node: AccessibilityNodeInfo,
        out: MutableSet<String>,
        depth: Int,
        maxChars: Int
    ) {
        if (depth > 28 || out.size > 120) return
        val text = nodeText(node).trim()
        if (text.isNotEmpty() && text.length <= 160) {
            out.add(text)
        }
        if (out.sumOf { it.length } > maxChars) return
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            collectTexts(child, out, depth + 1, maxChars)
        }
    }

    private fun nodeText(node: AccessibilityNodeInfo): String {
        val hint = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            node.hintText?.toString()
        } else {
            null
        }
        val parts = listOfNotNull(
            node.text?.toString(),
            node.contentDescription?.toString(),
            hint
        )
        return parts.joinToString(" ").trim()
    }

    private fun findFocusedEditable(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        val focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: return null
        return if (isEditable(focused)) focused else null
    }

    private fun findEditable(root: AccessibilityNodeInfo): AccessibilityNodeInfo? =
        findNodeMatchingPredicate(root) { node ->
            isEditable(node) && node.isVisibleToUser
        }

    private fun isEditable(node: AccessibilityNodeInfo): Boolean {
        val cls = node.className?.toString().orEmpty()
        return node.isEditable || cls.contains("EditText") || cls.contains("AutoComplete")
    }

    private fun findNodeByExactText(root: AccessibilityNodeInfo, text: String): AccessibilityNodeInfo? {
        val target = text.trim().lowercase(Locale.ROOT)
        return findNodeMatchingPredicate(root) { node ->
            val txt = node.text?.toString()?.trim()?.lowercase(Locale.ROOT).orEmpty()
            val desc = node.contentDescription?.toString()?.trim()?.lowercase(Locale.ROOT).orEmpty()
            (txt == target || desc == target) && node.isVisibleToUser
        }
    }

    // =====================================================================
    // Existing YouTube / recents automation
    // =====================================================================

    private suspend fun executeWhatsAppDraft(recipient: String, message: String) {
        val launched = openAppForPlan("WhatsApp", "com.whatsapp") ||
            openAppForPlan("WhatsApp Business", "com.whatsapp.w4b")
        if (!launched) return

        var ready = false
        for (i in 0 until 16) {
            delay(250L)
            val pkg = rootInActiveWindow?.packageName?.toString().orEmpty()
            if (pkg == "com.whatsapp" || pkg == "com.whatsapp.w4b") {
                ready = true
                break
            }
        }
        if (!ready) return
        delay(450L)

        // Ensure we are on WhatsApp main search or contact search
        val root1 = rootInActiveWindow ?: return
        var searchField = findEditable(root1)
        if (searchField == null) {
            val searchBtn = findNodeByIdContains(root1, "menuitem_search")
                ?: findNodeByDescriptionContains(root1, "Search")
                ?: findNodeByText(root1, "Search")
            if (searchBtn != null) {
                clickNodeOrParent(searchBtn)
                delay(550L)
                searchField = rootInActiveWindow?.let { findEditable(it) }
            }
        }

        if (searchField != null) {
            val args = Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, recipient)
            }
            searchField.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
            searchField.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
            delay(1100L)
        }

        // Tap first matching contact row below the search bar
        val root2 = rootInActiveWindow ?: return
        val matchNode = findNodeMatchingPredicate(root2) { node ->
            val txt = node.text?.toString().orEmpty()
            val id = node.viewIdResourceName?.lowercase(Locale.ROOT).orEmpty()
            node.isVisibleToUser &&
                !isEditable(node) &&
                txt.contains(recipient, ignoreCase = true) &&
                (id.contains("contact") || id.contains("name") || id.contains("row") || id.contains("title") || txt.length <= 60)
        } ?: findNodeByText(root2, recipient)

        if (matchNode != null && clickNodeOrParent(matchNode)) {
            delay(750L)
            if (message.isNotBlank()) {
                val root3 = rootInActiveWindow ?: return
                val entry = findNodeByIdContains(root3, "entry")
                    ?: findEditable(root3)
                if (entry != null) {
                    val msgArgs = Bundle().apply {
                        putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, message)
                    }
                    entry.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
                    entry.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, msgArgs)
                }
            }
        }
    }

    private suspend fun executePlayYouTube(query: String) {
        val launchIntent = packageManager.getLaunchIntentForPackage("com.google.android.youtube")
        if (launchIntent != null) {
            launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            startActivity(launchIntent)
        } else {
            val webIntent = Intent(
                Intent.ACTION_VIEW,
                Uri.parse("https://www.youtube.com/results?search_query=${Uri.encode(query)}")
            ).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
            runCatching { startActivity(webIntent) }
            return
        }

        // Wait for YouTube window to come to foreground
        var ready = false
        for (i in 0 until 15) {
            delay(250L)
            val root = rootInActiveWindow
            if (root?.packageName?.toString() == "com.google.android.youtube") {
                ready = true
                break
            }
        }
        if (!ready) return

        delay(350L)
        // Step 1: Tap Search icon if not already in search bar
        val root1 = rootInActiveWindow ?: return
        var editText = findEditable(root1)
        if (editText == null) {
            val searchBtn = findNodeByIdContains(root1, "menu_search")
                ?: findNodeByDescriptionContains(root1, "Search")
                ?: findNodeByDescriptionContains(root1, "खोजें")
            if (searchBtn != null) {
                clickNodeOrParent(searchBtn)
                delay(550L)
            }
        }

        // Step 2: Enter query into search EditText
        val root2 = rootInActiveWindow ?: return
        editText = findEditable(root2)
        if (editText != null) {
            val args = Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, query)
            }
            editText.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
            editText.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
            delay(650L)

            // Try IME search action or first suggestion
            val root3 = rootInActiveWindow
            val suggestion = root3?.let { findYouTubeSuggestion(it, query) }
            if (suggestion != null) {
                clickNodeOrParent(suggestion)
            } else {
                editText.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
            }
        } else {
            // Fallback to deep-link search
            val searchIntent = Intent(
                Intent.ACTION_VIEW,
                Uri.parse("https://www.youtube.com/results?search_query=${Uri.encode(query)}")
            ).apply {
                setPackage("com.google.android.youtube")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching { startActivity(searchIntent) }
        }

        // Step 3: Wait for search results and tap the first non-ad video
        delay(1700L)
        val root4 = rootInActiveWindow ?: return
        val firstVideo = findFirstPlayableYouTubeResult(root4)
        if (firstVideo != null) {
            clickNodeOrParent(firstVideo)
        }
    }

    private suspend fun executeCloseAppInRecents(appName: String) {
        performGlobalAction(GLOBAL_ACTION_RECENTS)
        delay(750L)

        val root = rootInActiveWindow ?: return
        val rawLower = appName.trim().lowercase(Locale.ROOT)
        val targetLower = when (rawLower) {
            "यूट्यूब", "ютуб" -> "youtube"
            "व्हाट्सएप", "वाट्सएप", "ватсап" -> "whatsapp"
            "मैप", "मैप्स", "गूगल मैप्स", "карты" -> "maps"
            "क्रोम", "хром" -> "chrome"
            "इंस्टाग्राम", "инстаграм" -> "instagram"
            "टेलीग्राम", "телеграм" -> "telegram"
            "स्पॉटिफाई", "спотифай" -> "spotify"
            "पेटीएम" -> "paytm"
            else -> rawLower
        }
        // Find node matching target app name, explicitly ignoring "Clear all" / "Close all"
        val match = findNodeMatchingPredicate(root) { node ->
            val txt = node.text?.toString()?.lowercase(Locale.ROOT).orEmpty()
            val desc = node.contentDescription?.toString()?.lowercase(Locale.ROOT).orEmpty()
            val combined = "$txt $desc"
            val isClearAll = combined.contains("clear all") || combined.contains("close all")
            !isClearAll && (txt.contains(targetLower) || desc.contains(targetLower))
        } ?: return

        // Try direct close/dismiss button inside same card container first
        val rect = Rect()
        match.getBoundsInScreen(rect)
        if (!rect.isEmpty) {
            val dm = resources.displayMetrics
            val centerX = rect.centerX().toFloat().coerceIn(80f, dm.widthPixels - 80f)
            val startY = (dm.heightPixels * 0.52f)
            val endY = (dm.heightPixels * 0.10f)
            val path = Path().apply {
                moveTo(centerX, startY)
                lineTo(centerX, endY)
            }
            val stroke = GestureDescription.StrokeDescription(path, 0L, 240L)
            dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(), null, null)
        }
    }

    private fun findSkipAdNode(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        return findNodeMatchingPredicate(root) { node ->
            val txt = node.text?.toString()?.trim()?.lowercase(Locale.ROOT).orEmpty()
            val desc = node.contentDescription?.toString()?.trim()?.lowercase(Locale.ROOT).orEmpty()
            val id = node.viewIdResourceName?.lowercase(Locale.ROOT).orEmpty()
            val isSkipId = id.contains("skip_ad_button")
            val isSkipText = txt == "skip" || txt == "skip ad" || txt == "skip ads" ||
                desc == "skip" || desc == "skip ad" || desc == "skip ads" ||
                txt.contains("विज्ञापन छोड़ें")
            (isSkipId || isSkipText) && node.isVisibleToUser
        }
    }

    private fun findYouTubeSuggestion(root: AccessibilityNodeInfo, query: String): AccessibilityNodeInfo? {
        val firstWord = query.split(" ").firstOrNull()?.lowercase(Locale.ROOT).orEmpty()
        return findNodeMatchingPredicate(root) { node ->
            val id = node.viewIdResourceName?.lowercase(Locale.ROOT).orEmpty()
            val txt = node.text?.toString()?.lowercase(Locale.ROOT).orEmpty()
            (id.contains("text") || id.contains("suggestion")) &&
                node.className?.toString()?.contains("EditText") != true &&
                firstWord.isNotEmpty() && txt.contains(firstWord) && node.isVisibleToUser
        }
    }

    private fun findFirstPlayableYouTubeResult(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        val dm = resources.displayMetrics
        val minY = (dm.heightPixels * 0.16f).toInt()
        val maxY = (dm.heightPixels * 0.85f).toInt()
        return findNodeMatchingPredicate(root) { node ->
            if (!node.isVisibleToUser || !node.isClickable) return@findNodeMatchingPredicate false
            val desc = node.contentDescription?.toString().orEmpty()
            val lower = desc.lowercase(Locale.ROOT)
            val bounds = Rect().also { node.getBoundsInScreen(it) }
            val inMainArea = bounds.top in minY..maxY && bounds.height() > 140 && bounds.width() > dm.widthPixels / 2
            val isAd = lower.startsWith("ad ") || lower.contains("sponsored") || lower.contains("visit advertiser")
            val looksLikeVideo = lower.contains("minute") || lower.contains("second") ||
                lower.contains("views") || lower.contains("ago") || bounds.height() > 260
            inMainArea && !isAd && looksLikeVideo
        }
    }

    private fun findNodeByIdContains(root: AccessibilityNodeInfo, idPart: String): AccessibilityNodeInfo? {
        val target = idPart.lowercase(Locale.ROOT)
        return findNodeMatchingPredicate(root) { node ->
            node.viewIdResourceName?.lowercase(Locale.ROOT)?.contains(target) == true && node.isVisibleToUser
        }
    }

    private fun findNodeByDescriptionContains(root: AccessibilityNodeInfo, descPart: String): AccessibilityNodeInfo? {
        val target = descPart.lowercase(Locale.ROOT)
        return findNodeMatchingPredicate(root) { node ->
            node.contentDescription?.toString()?.lowercase(Locale.ROOT)?.contains(target) == true && node.isVisibleToUser
        }
    }

    private fun findNodeByText(root: AccessibilityNodeInfo, textPart: String): AccessibilityNodeInfo? {
        val target = textPart.lowercase(Locale.ROOT)
        return findNodeMatchingPredicate(root) { node ->
            val txt = node.text?.toString()?.lowercase(Locale.ROOT).orEmpty()
            val desc = node.contentDescription?.toString()?.lowercase(Locale.ROOT).orEmpty()
            (txt.contains(target) || desc.contains(target)) && node.isVisibleToUser
        }
    }

    private fun findNodeMatchingPredicate(
        node: AccessibilityNodeInfo,
        predicate: (AccessibilityNodeInfo) -> Boolean
    ): AccessibilityNodeInfo? {
        if (predicate(node)) return node
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            val found = findNodeMatchingPredicate(child, predicate)
            if (found != null) return found
        }
        return null
    }

    private fun clickNodeOrParent(node: AccessibilityNodeInfo): Boolean {
        var current: AccessibilityNodeInfo? = node
        while (current != null) {
            if (current.isClickable) {
                return current.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            }
            current = current.parent
        }
        val rect = Rect()
        node.getBoundsInScreen(rect)
        if (!rect.isEmpty) {
            val path = Path().apply { moveTo(rect.centerX().toFloat(), rect.centerY().toFloat()) }
            val stroke = GestureDescription.StrokeDescription(path, 0L, 60L)
            return dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(), null, null)
        }
        return false
    }

    private fun swipeVertical(fromFraction: Float, toFraction: Float): Boolean {
        val dm = resources.displayMetrics
        val x = dm.widthPixels / 2f
        val startY = dm.heightPixels * fromFraction
        val endY = dm.heightPixels * toFraction
        val path = Path().apply {
            moveTo(x, startY)
            lineTo(x, endY)
        }
        val stroke = GestureDescription.StrokeDescription(path, 0L, 260L)
        return dispatchGesture(
            GestureDescription.Builder().addStroke(stroke).build(),
            null,
            null
        )
    }
}
