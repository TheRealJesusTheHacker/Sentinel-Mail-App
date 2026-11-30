package net.sentinelsafeguard.mailapp.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import net.sentinelsafeguard.mailapp.data.AccountRepository
import net.sentinelsafeguard.mailapp.data.MailAccount
import net.sentinelsafeguard.mailapp.data.MailCacheApi
import net.sentinelsafeguard.mailapp.data.SecureStoreApi
import net.sentinelsafeguard.mailapp.data.SettingsStoreApi
import net.sentinelsafeguard.mailapp.data.cache.CachePolicy
import net.sentinelsafeguard.mailapp.data.mail.AddressBook
import net.sentinelsafeguard.mailapp.data.mail.AllFolderSearch
import net.sentinelsafeguard.mailapp.data.mail.ComposeModel
import net.sentinelsafeguard.mailapp.data.mail.InlineImages
import net.sentinelsafeguard.mailapp.data.mail.MailFolder
import net.sentinelsafeguard.mailapp.data.mail.MailMessage
import net.sentinelsafeguard.mailapp.data.mail.MailQuota
import net.sentinelsafeguard.mailapp.data.mail.MailRules
import net.sentinelsafeguard.mailapp.data.mail.MailService
import net.sentinelsafeguard.mailapp.data.mail.MailSummary
import net.sentinelsafeguard.mailapp.data.mail.RecentSearches
import net.sentinelsafeguard.mailapp.data.mail.SearchFilter
import net.sentinelsafeguard.mailapp.data.mail.SnoozeLogic
import net.sentinelsafeguard.mailapp.notify.SnoozeProcessor

/**
 * The screen layer's single gateway to the engine. Every call
 * resolves the ACTIVE account through [AccountRepository] (the
 * multi-account seam) and a [MailService] built for it, so no
 * screen ever touches a store or a password directly.
 */
class MailViewModel(
    val secureStore: SecureStoreApi,
    val settingsStore: SettingsStoreApi,
    /** The 1.2.0 encrypted offline cache. Bound to the account
     * whenever one is active; wiped on sign-out. */
    val cache: MailCacheApi,
    /** Platform sign-out hook: Android cancels the periodic
     * WorkManager check; desktop has no background worker to
     * cancel (its checker is the in-process loop below). */
    private val onSignOutPlatform: () -> Unit = {},
    /** Crash capture (1.3.0): the platform installs the default
     * handler itself (Application / main, before anything else
     * can fail) and hands the same instance here so the root
     * scope's failures land in the same report store the
     * Settings diagnostics surface reads. */
    private val crashCapture: net.sentinelsafeguard.mailapp.data.CrashCapture? = null,
    /** New-mail announcement hook (1.3.0): fired with the header
     * summaries whenever the DESKTOP IDLE session sees arrivals.
     * Desktop's platform layer turns it into tray notifications;
     * Android passes nothing — its announcements come from the
     * IDLE foreground service / periodic worker instead, never
     * both. */
    private val onNewMailArrived: (List<MailSummary>) -> Unit = {},
    /** This build's versionCode for the update check — Android's
     * BuildConfig value. Desktop passes null: the versions feed
     * carries Android editions only, so the desktop check
     * honestly reports no signal (see UpdateCheck). */
    private val updateVersionCode: Long? = null,
) {

    private val accounts = AccountRepository(secureStore)

    /** The view model's own main scope (desktop port seam,
     * 2026-11-13: this class was an AndroidViewModel; it is now a
     * plain class both platforms construct with their own stores —
     * Android retains it via MailViewModelHolder, exactly the
     * Academy port's shape. Dispatchers.Main is the Android main
     * dispatcher on the phone and the Swing dispatcher on
     * desktop; viewModelScope used Main.immediate likewise.)
     * 1.3.0: the crash capture's coroutine handler rides the
     * scope, so a root-scope failure is recorded, not vanished. */
    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.Main.immediate +
            (crashCapture?.coroutineExceptionHandler()
                ?: kotlin.coroutines.EmptyCoroutineContext),
    )

    /** Release the scope (holder onCleared / desktop dispose). */
    fun close() {
        activeWatcher?.close()
        scope.cancel()
    }

    private var service: MailService? = null

    var account: MailAccount? by mutableStateOf(null)
        private set

    var locked: Boolean by mutableStateOf(false)
        private set

    var folders: List<MailFolder> by mutableStateOf(emptyList())
        private set
    var foldersLoading: Boolean by mutableStateOf(false)
        private set
    var foldersError: String? by mutableStateOf(null)
        private set

    /** True when the FOLDER TREE on screen is the offline
     * cache's saved copy (set only by [loadFolders]) — the
     * folder banner keys off this. The message list and the
     * reader carry their own saved-copy state ([listFromCache],
     * LoadedMessage.fromCache): before 1.2.2 this one flag was
     * stretched over all three surfaces, so a live list could
     * wear a "saved copy" banner — or a saved list none —
     * depending on which load happened to fall back (D3). */
    var offline: Boolean by mutableStateOf(false)
        private set

    /** True when the message LIST on screen is the cache's
     * saved copy (set by [loadMessages] on both paths). */
    var listFromCache: Boolean by mutableStateOf(false)
        private set

    /** Correspondents harvested from this account's own mail —
     * the autocomplete book. Device-only. */
    var correspondents: List<AddressBook.Entry> by mutableStateOf(emptyList())
        private set

    /** The server's storage answer, when it gives one (null =
     * no surface, by design). */
    var quota: MailQuota? by mutableStateOf(null)
        private set

    var recentSearches: List<String> by mutableStateOf(emptyList())
        private set

    init {
        account = accounts.activeAccount()
        locked = isLockArmed()
        recentSearches = RecentSearches.decode(settingsStore.recentSearchesEncoded)
        if (account != null) {
            refreshService()
            cache.bindAccount(account!!.address)
            correspondents = cache.loadCorrespondents()
            // Snoozed mail also returns when the app opens.
            scope.launch {
                runCatching { SnoozeProcessor.processDue(secureStore, settingsStore) }
            }
            loadQuota()
        }
    }

    // ---- account / lock ----

    /** The lock is armed by the setting alone; the lock screen
     * offers biometrics / device credential, plus the app PIN when
     * one has been set. */
    fun isLockArmed(): Boolean = settingsStore.appLockEnabled

    fun lockNow() {
        if (settingsStore.appLockEnabled) locked = true
    }

    fun unlock() {
        locked = false
    }

    private fun refreshService() {
        service = account?.let { accounts.serviceFor(it) }
    }

    fun signIn(
        address: String,
        password: String,
        host: String?,
        imapPort: Int?,
        smtpPort: Int?,
        onResult: (String?) -> Unit,
    ) {
        scope.launch {
            try {
                val config = net.sentinelsafeguard.mailapp.config.MailConfig.production(
                    host?.takeIf { it.isNotBlank() } ?: "mail.sentinelsafeguard.net",
                ).copy(
                    imapPort = imapPort ?: 993,
                    smtpPort = smtpPort ?: 587,
                )
                MailService(config).verifyCredentials(address, password)
                accounts.saveAccount(address, password, host, imapPort, smtpPort)
                account = accounts.activeAccount()
                refreshService()
                account?.let { cache.bindAccount(it.address) }
                loadFolders()
                loadQuota()
                onResult(null)
            } catch (e: Exception) {
                onResult(friendlyError(e))
            }
        }
    }

    fun signOut() {
        folderRetryJob?.cancel()
        folderRetryJob = null
        activeWatcher?.close()
        service?.clearCache()
        cache.clearAll()
        accounts.signOut()
        settingsStore.clear()
        onSignOutPlatform()
        account = null
        service = null
        folders = emptyList()
        correspondents = emptyList()
        quota = null
        offline = false
        listFromCache = false
    }

    // ---- engine gateway ----

    private fun requireService(): MailService =
        service ?: throw IllegalStateException("Not signed in.")

    private fun requireAccount(): MailAccount =
        account ?: throw IllegalStateException("Not signed in.")

    fun loadFolders() {
        val acc = account ?: return
        foldersLoading = true
        foldersError = null
        scope.launch { refreshFolders(acc) }
    }

    /** One folder-tree load, shared by [loadFolders] and the
     * offline retry chain. Success is the ONLY writer of
     * offline = false on this surface, and it also cancels any
     * pending retry — the flag can never latch (1.2.3): before,
     * a failure set offline = true and nothing ever tried again
     * on its own, so one dropped connection at app open left the
     * offline banner up until the owner happened to force a
     * reload — the app "just said offline all the time" even
     * with the network long back. */
    private suspend fun refreshFolders(acc: MailAccount) {
        try {
            val fresh = requireService().listFolders(acc.address, acc.password)
            folders = fresh
            offline = false
            folderRetryJob?.cancel()
            cache.saveFolders(fresh)
        } catch (e: Exception) {
            val saved = cache.loadFolders()
            if (!saved.isNullOrEmpty()) {
                // Offline: the saved tree stands in, labeled
                // by the screen's offline banner (foldersError
                // stays null — this is a state, not a failure).
                folders = saved
                offline = true
                scheduleFolderRetry()
            } else {
                foldersError = friendlyError(e)
            }
        } finally {
            foldersLoading = false
        }
    }

    /** The pending offline retry chain for the folder tree
     * (1.2.3): bounded — three attempts at 15s / 45s / 120s —
     * after which the banner stays until a user action (open a
     * folder, pull to refresh, reopen the app) tries again. At
     * most one chain runs at a time; a success anywhere cancels
     * it, as does sign-out. */
    private var folderRetryJob: Job? = null

    private fun scheduleFolderRetry() {
        if (folderRetryJob?.isActive == true) return
        val acc = account ?: return
        folderRetryJob = scope.launch {
            for (waitMs in longArrayOf(15_000L, 45_000L, 120_000L)) {
                delay(waitMs)
                if (!offline || account?.address != acc.address) return@launch
                refreshFolders(acc)
                if (!offline) return@launch
            }
        }
    }

    /** When the folder tree on screen was saved (for the offline
     * label); 0 when it is live. */
    fun foldersSavedAtMs(): Long =
        if (offline) cache.savedAtMs(CachePolicy.Kind.FOLDERS, "tree") else 0L

    /**
     * Cache first, then the network (1.2.3, perf audit F3):
     * when the encrypted cache holds this folder's page,
     * [onCached] receives it BEFORE the network call, so the
     * list renders immediately and the live page replaces it
     * when it lands — the app is usable while it reconnects
     * instead of sitting on a spinner behind an offline banner.
     * Every live page is written through to the cache and folded
     * into the correspondent book; when the network can't
     * answer, the saved page stands (and says so via
     * [listFromCache] + [cachedListAtMs]). A live page also
     * heals the folder tree's offline flag: [loadFolders] stays
     * the flag's single writer, but a proven connection is what
     * triggers its retry.
     */
    suspend fun loadMessages(
        folder: String,
        forceRefresh: Boolean = false,
        onCached: ((List<MailSummary>) -> Unit)? = null,
    ): List<MailSummary> {
        val acc = requireAccount()
        if (onCached != null) {
            cache.loadSummaries(folder)?.let { saved ->
                listFromCache = true
                onCached(saved)
            }
        }
        return try {
            val fresh = requireService()
                .listMessages(acc.address, acc.password, folder, forceRefresh = forceRefresh)
            cache.saveSummaries(folder, fresh)
            harvest(fresh)
            listFromCache = false
            if (offline) loadFolders()
            if (folder.equals("INBOX", ignoreCase = true)) markInboxSeen()
            fresh
        } catch (e: Exception) {
            val saved = cache.loadSummaries(folder)
            if (saved != null) {
                listFromCache = true
                saved
            } else {
                throw e
            }
        }
    }

    /** Saved-at for a folder's cached list (0 when the on-screen
     * list is live). */
    fun cachedListAtMs(folder: String): Long =
        cache.savedAtMs(CachePolicy.Kind.SUMMARIES, "list|$folder")

    /**
     * Mail the owner has already SEEN in this app must not later
     * arrive as a "new mail" notification: viewing the inbox
     * advances the checker's baseline to the server's current
     * high-water mark (same UIDVALIDITY discipline as the
     * worker — a validity change re-baselines rather than
     * notifying).
     */
    private fun markInboxSeen() {
        val acc = account ?: return
        scope.launch {
            runCatching {
                val (validity, maxUid) = requireService()
                    .inboxState(acc.address, acc.password)
                when {
                    validity != settingsStore.lastSeenInboxUidValidity -> {
                        settingsStore.lastSeenInboxUidValidity = validity
                        settingsStore.lastSeenInboxUid = maxUid
                    }
                    maxUid > settingsStore.lastSeenInboxUid ->
                        settingsStore.lastSeenInboxUid = maxUid
                }
            }
        }
    }

    private fun harvest(summaries: List<MailSummary>) {
        val acc = account ?: return
        if (summaries.isEmpty()) return
        correspondents = AddressBook.harvest(summaries, acc.address, correspondents)
        cache.saveCorrespondents(correspondents)
    }

    suspend fun search(
        folder: String,
        query: String,
        filter: SearchFilter = SearchFilter.ALL,
    ): List<MailSummary> {
        val acc = requireAccount()
        return requireService().search(acc.address, acc.password, folder, query, filter = filter)
    }

    /** All-folders search (1.2.0) over the mailbox's real folder
     * list — the offline tree when the live one isn't loaded. */
    suspend fun searchAll(
        query: String,
        filter: SearchFilter = SearchFilter.ALL,
    ): AllFolderSearch {
        val acc = requireAccount()
        val names = folders.map { it.name }
            .ifEmpty { cache.loadFolders()?.map { it.name } ?: listOf("INBOX") }
        return requireService().searchAll(acc.address, acc.password, query, names, filter)
    }

    fun recordSearch(query: String) {
        recentSearches = RecentSearches.add(recentSearches, query)
        settingsStore.recentSearchesEncoded = RecentSearches.encode(recentSearches)
    }

    /** An opened message, and whether it came from the offline
     * cache rather than the server. A cached open does NOT mark
     * the message read anywhere — it can't, honestly. */
    data class LoadedMessage(
        val message: MailMessage,
        val fromCache: Boolean,
        val savedAtMs: Long,
    )

    suspend fun loadMessage(folder: String, uid: Long): LoadedMessage {
        val acc = requireAccount()
        return try {
            val fresh = requireService().getMessage(acc.address, acc.password, folder, uid)
            cache.saveMessage(folder, fresh)
            LoadedMessage(fresh, fromCache = false, savedAtMs = 0L)
        } catch (e: Exception) {
            val saved = cache.loadMessage(folder, uid)
            if (saved != null) {
                // The LoadedMessage itself carries the saved-copy
                // truth for the reader's banner; the folder-tree
                // flag is not this surface's to move.
                LoadedMessage(
                    saved,
                    fromCache = true,
                    savedAtMs = cache.savedAtMs(
                        CachePolicy.Kind.MESSAGE, "msg|$folder|$uid",
                    ),
                )
            } else {
                throw e
            }
        }
    }

    suspend fun inlineImages(folder: String, uid: Long): Map<String, InlineImages.Part> {
        val acc = requireAccount()
        return requireService().inlineImages(acc.address, acc.password, folder, uid)
    }

    suspend fun downloadAttachment(folder: String, uid: Long, partIndex: String): ByteArray {
        val acc = requireAccount()
        return requireService().downloadAttachment(acc.address, acc.password, folder, uid, partIndex)
    }

    suspend fun archive(folder: String, uid: Long) {
        val acc = requireAccount()
        requireService().archive(acc.address, acc.password, folder, uid)
    }

    suspend fun delete(folder: String, uid: Long) {
        val acc = requireAccount()
        requireService().delete(acc.address, acc.password, folder, uid)
    }

    suspend fun moveTo(folder: String, uid: Long, target: String) {
        val acc = requireAccount()
        requireService().moveTo(acc.address, acc.password, folder, uid, target)
    }

    suspend fun setSeen(folder: String, uid: Long, seen: Boolean) {
        val acc = requireAccount()
        requireService().setSeen(acc.address, acc.password, folder, uid, seen)
    }

    suspend fun setStarred(folder: String, uid: Long, starred: Boolean) {
        val acc = requireAccount()
        requireService().setStarred(acc.address, acc.password, folder, uid, starred)
    }

    suspend fun send(fromFolder: String, model: ComposeModel) {
        val acc = requireAccount()
        requireService().send(acc.address, acc.password, fromFolder, model)
        // A sent draft is consumed: remove its Drafts copy.
        if (model.draftUid != null) {
            runCatching {
                requireService().deleteDraft(acc.address, acc.password, model.draftUid)
            }
        }
    }

    suspend fun saveDraft(model: ComposeModel): Long {
        val acc = requireAccount()
        return requireService().saveDraft(acc.address, acc.password, model)
    }

    suspend fun openDraft(draftUid: Long): ComposeModel {
        val acc = requireAccount()
        return requireService().openDraft(acc.address, acc.password, draftUid)
    }

    suspend fun deleteDraft(draftUid: Long) {
        val acc = requireAccount()
        requireService().deleteDraft(acc.address, acc.password, draftUid)
    }

    // ---- folder management (1.2.0) ----

    private fun nameProblemText(problem: MailRules.NameProblem): String = when (problem) {
        MailRules.NameProblem.BLANK -> "Give the folder a name first."
        MailRules.NameProblem.TOO_LONG -> "That name is too long — 64 characters at most."
        MailRules.NameProblem.EMPTY_SEGMENT -> "That name has an empty section (a doubled, leading, or trailing separator)."
        MailRules.NameProblem.SHARED_NAMESPACE -> "Names beginning with \"Shared\" belong to the shared folders, which are managed on the server."
        MailRules.NameProblem.BAD_CHARS -> "That name contains a character folder names can't use."
    }

    private val blockedSpecialText =
        "That folder has a job — Inbox, Sent, Drafts, Archive, Trash, and Junk are the mailbox's furniture and can't be renamed or deleted."

    /** Create a personal folder. The callback gets null on
     * success or the honest refusal (ours or the server's). */
    fun createFolder(name: String, onResult: (String?) -> Unit) {
        val acc = account ?: return onResult("Not signed in.")
        MailRules.validateFolderName(name)?.let { return onResult(nameProblemText(it)) }
        scope.launch {
            try {
                requireService().createFolder(acc.address, acc.password, name.trim())
                loadFolders()
                onResult(null)
            } catch (e: Exception) {
                onResult(friendlyError(e))
            }
        }
    }

    /** Rename a folder's LAST name segment (its leaf) — the rest
     * of its path, and anything filed under it, is untouched.
     * Shared folders go to the server for the honest answer. */
    fun renameFolder(folder: MailFolder, newLeaf: String, onResult: (String?) -> Unit) {
        val acc = account ?: return onResult("Not signed in.")
        if (MailRules.manageRail(folder.name, folder.attributes) ==
            MailRules.ManageRail.BLOCKED_SPECIAL
        ) {
            return onResult(blockedSpecialText)
        }
        MailRules.validateFolderName(newLeaf)?.let { return onResult(nameProblemText(it)) }
        val delimiter = if ('/' in folder.name) '/' else '.'
        val parent = folder.name.substringBeforeLast(delimiter, "")
        val target = if (parent.isEmpty()) newLeaf.trim()
        else parent + delimiter + newLeaf.trim()
        scope.launch {
            try {
                requireService().renameFolder(acc.address, acc.password, folder.name, target)
                loadFolders()
                onResult(null)
            } catch (e: Exception) {
                onResult(friendlyError(e))
            }
        }
    }

    /** Delete a folder and its contents (the UI confirms with
     * the count first). Same rails as rename. */
    fun deleteFolder(folder: MailFolder, onResult: (String?) -> Unit) {
        val acc = account ?: return onResult("Not signed in.")
        if (MailRules.manageRail(folder.name, folder.attributes) ==
            MailRules.ManageRail.BLOCKED_SPECIAL
        ) {
            return onResult(blockedSpecialText)
        }
        scope.launch {
            try {
                requireService().deleteFolder(acc.address, acc.password, folder.name)
                loadFolders()
                onResult(null)
            } catch (e: Exception) {
                onResult(friendlyError(e))
            }
        }
    }

    // ---- quota (1.2.0) ----

    fun loadQuota() {
        val acc = account ?: return
        scope.launch {
            quota = runCatching {
                requireService().quota(acc.address, acc.password)
            }.getOrNull()
        }
    }

    // ---- snooze (1.2.0) ----

    /**
     * Move a message to Snoozed and record its return. The
     * record is keyed by Message-ID; a message whose headers
     * carry none is fetched first (rare — the list now fetches
     * Message-ID with the envelope).
     */
    suspend fun snooze(folder: String, summary: MailSummary, choice: SnoozeLogic.Choice) {
        val acc = requireAccount()
        // The fallback lookup is headers-only and READ_ONLY
        // (1.2.2, D6): 1.2.0/1.2.1 opened the whole message
        // READ_WRITE here, which marked it SEEN on the server
        // and pulled its full body just to learn its ID.
        val messageId = summary.messageId
            ?: requireService().messageIdForUid(acc.address, acc.password, folder, summary.uid)
            ?: throw IllegalStateException(
                "That message carries no Message-ID, so its return can't be tracked. Snooze isn't available for it."
            )
        requireService().moveTo(
            acc.address, acc.password, folder, summary.uid, MailRules.snoozedTarget(),
        )
        val records = SnoozeLogic.decode(settingsStore.snoozeRecordsEncoded)
        val record = SnoozeLogic.Record(
            messageId = messageId,
            originFolder = folder,
            returnAtMs = SnoozeLogic.returnTimeMs(choice, System.currentTimeMillis()),
            subject = summary.subject,
        )
        settingsStore.snoozeRecordsEncoded =
            SnoozeLogic.encode(SnoozeLogic.upsert(records, record))
    }

    /** Process any due snooze returns now (also runs on the
     * periodic checker's tick). */
    fun processSnoozes(onDone: () -> Unit = {}) {
        scope.launch {
            runCatching { SnoozeProcessor.processDue(secureStore, settingsStore) }
            loadFolders()
            onDone()
        }
    }

    // ---- desktop running checker (desktop port, 2026-11-13;
    // ---- IDLE-first since 1.1.0) ----

    private var runningChecker: Job? = null

    /** The live IDLE watcher, so sign-out / close can interrupt
     * a blocked idle at once instead of waiting it out. */
    @Volatile
    private var activeWatcher: net.sentinelsafeguard.mailapp.data.mail.IdleWatcher? = null

    /**
     * DESKTOP ONLY — never called on Android, where the IDLE
     * foreground service + periodic WorkManager check own this
     * job. While the desktop app is RUNNING:
     *
     * - With push on and notifications on, an [IdleWatcher]
     *   session holds its own connection and hears about new
     *   mail as it arrives; arrivals fire [onNewMailArrived]
     *   (the platform turns them into tray notifications) and
     *   refresh the folder tree. The baseline discipline is the
     *   family's one: first sight and UIDVALIDITY changes
     *   re-baseline silently.
     * - Otherwise (push off, notifications off, signed out,
     *   locked, or the watcher dropped), the loop falls back to
     *   polling on the user's chosen interval, exactly as
     *   before; due snooze returns ride the poll tick, and also
     *   run whenever an IDLE session ends.
     *
     * When the app is closed nothing runs and nothing claims
     * otherwise.
     */
    fun startRunningChecker() {
        if (runningChecker != null) return
        runningChecker = scope.launch {
            while (isActive) {
                val acc = account
                val idleWanted = acc != null && !locked &&
                    net.sentinelsafeguard.mailapp.data.mail.IdleLogic.shouldRun(
                        hasAccount = true,
                        pushEnabled = settingsStore.pushEnabled,
                        notificationsEnabled = settingsStore.notificationsEnabled,
                    )
                if (idleWanted) {
                    runIdleSession(acc)
                    runCatching { SnoozeProcessor.processDue(secureStore, settingsStore) }
                } else {
                    val minutes = settingsStore.checkIntervalMinutes
                    delay(if (minutes > 0) minutes * 60_000L else 60_000L)
                    val current = account ?: continue
                    if (minutes <= 0 || locked) continue
                    pollTick(current)
                }
            }
        }
    }

    /** One interval-poll tick: the pre-IDLE desktop behavior,
     * unchanged — snooze returns, baseline, quiet tree refresh. */
    private suspend fun pollTick(acc: MailAccount) {
        runCatching { SnoozeProcessor.processDue(secureStore, settingsStore) }
        runCatching {
            val (validity, maxUid) = requireService()
                .inboxState(acc.address, acc.password)
            when {
                validity != settingsStore.lastSeenInboxUidValidity -> {
                    settingsStore.lastSeenInboxUidValidity = validity
                    settingsStore.lastSeenInboxUid = maxUid
                }
                maxUid > settingsStore.lastSeenInboxUid -> {
                    settingsStore.lastSeenInboxUid = maxUid
                    val fresh = requireService()
                        .listFolders(acc.address, acc.password)
                    folders = fresh
                    offline = false
                    cache.saveFolders(fresh)
                }
            }
        }
    }

    /** One IDLE session: connect the watcher, decide on every
     * wake, block in idle again. Returns when the session should
     * end (sign-out, lock, settings change, or a dropped
     * connection after a backoff pause) — the outer loop then
     * re-evaluates from the top. */
    private suspend fun runIdleSession(acc: MailAccount) {
        val watcher = net.sentinelsafeguard.mailapp.data.mail.IdleWatcher(acc.config)
        activeWatcher = watcher
        try {
            kotlinx.coroutines.withContext(Dispatchers.IO) {
                watcher.connect(acc.address, acc.password)
            }
            var failures = 0
            while (scope.isActive && account?.address == acc.address && !locked &&
                settingsStore.pushEnabled && settingsStore.notificationsEnabled
            ) {
                try {
                    val (validity, maxUid) = kotlinx.coroutines.withContext(Dispatchers.IO) {
                        watcher.inboxState()
                    }
                    when (val decision = net.sentinelsafeguard.mailapp.data.mail.IdleLogic.decide(
                        baselineValidity = settingsStore.lastSeenInboxUidValidity,
                        baselineMaxUid = settingsStore.lastSeenInboxUid,
                        validity = validity,
                        maxUid = maxUid,
                    )) {
                        is net.sentinelsafeguard.mailapp.data.mail.IdleLogic.Decision.Rebaseline -> {
                            settingsStore.lastSeenInboxUidValidity = decision.validity
                            settingsStore.lastSeenInboxUid = decision.maxUid
                        }
                        is net.sentinelsafeguard.mailapp.data.mail.IdleLogic.Decision.NewMail -> {
                            settingsStore.lastSeenInboxUidValidity = validity
                            settingsStore.lastSeenInboxUid = decision.maxUid
                            val summaries = kotlinx.coroutines.withContext(Dispatchers.IO) {
                                watcher.fetchNewSummaries(
                                    decision.fromUidExclusive,
                                    decision.maxUid,
                                    net.sentinelsafeguard.mailapp.data.mail.IdleLogic.MAX_FETCH_PER_WAKE,
                                )
                            }
                            if (summaries.isNotEmpty()) {
                                onNewMailArrived(summaries)
                                loadFolders()
                            }
                        }
                        net.sentinelsafeguard.mailapp.data.mail.IdleLogic.Decision.Nothing -> Unit
                    }
                    failures = 0
                    kotlinx.coroutines.withContext(Dispatchers.IO) { watcher.idleOnce() }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    failures++
                    delay(
                        net.sentinelsafeguard.mailapp.data.mail.IdleLogic.backoffMs(failures),
                    )
                    // A sick connection is dropped and rebuilt
                    // once; a second failure ends the session and
                    // the outer loop decides what happens next.
                    if (failures >= 2) return
                    kotlinx.coroutines.withContext(Dispatchers.IO) {
                        watcher.connect(acc.address, acc.password)
                    }
                }
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            // Connect itself failed: pause, then let the outer
            // loop re-evaluate (it may poll instead).
            delay(15_000L)
        } finally {
            if (activeWatcher === watcher) activeWatcher = null
            watcher.close()
        }
    }

    // ---- crash report + update check (1.3.0) ----

    /** The stored crash report for the Settings diagnostics
     * surface, if one is waiting. */
    fun crashReport(): String? = crashCapture?.pendingReport()

    /** The user handed the report over (share/save fired). */
    fun crashReportShared() {
        crashCapture?.onShared()
    }

    /** The user cleared the report from Diagnostics. */
    fun clearCrashReport() {
        crashCapture?.clear()
    }

    var updateResult: net.sentinelsafeguard.mailapp.data.UpdateCheck.Result?
        by mutableStateOf(null)
        private set

    var updateChecking: Boolean by mutableStateOf(false)
        private set

    private var autoUpdateChecked = false

    /**
     * Check the site's versions feed. The launch check runs once
     * per process ([manual] = false); the Settings button always
     * runs. Never downloads, never installs — an Available result
     * hands the user the products page, nothing more.
     */
    fun checkForUpdates(manual: Boolean) {
        if (updateChecking) return
        if (!manual && autoUpdateChecked) return
        autoUpdateChecked = true
        updateChecking = true
        scope.launch {
            updateResult = kotlinx.coroutines.withContext(Dispatchers.IO) {
                runCatching {
                    net.sentinelsafeguard.mailapp.data.UpdateCheck.fetch(updateVersionCode)
                }.getOrElse { e ->
                    net.sentinelsafeguard.mailapp.data.UpdateCheck.Result.Failed(
                        e.message ?: "check failed",
                    )
                }
            }
            updateChecking = false
        }
    }

    // ---- signatures (1.2.0) ----

    /** The signature for the identity a compose session from
     * [fromFolder] sends as — the shared-folder identity rule in
     * MailRules decides, the signature follows the identity. */
    fun signatureFor(fromFolder: String): String {
        val acc = account ?: return ""
        val identity = MailRules.identityForFolder(fromFolder, acc.address)
        return if (identity.equals(MailRules.SHARED_ADDRESS, ignoreCase = true)) {
            settingsStore.signatureShared
        } else {
            settingsStore.signaturePersonal
        }
    }

    companion object {
        /** Server refusals and network failures, in plain words —
         * never a stack trace, never a credential.
         *
         * The mapping walks the whole cause chain (1.0.3): the
         * mail stack wraps the real failure — a connect timeout
         * arrives as a MessagingException whose CAUSE is the
         * SocketTimeoutException, and its own message is the raw
         * "Couldn't connect to host, port: …, timeout …" string.
         * The old mapping looked only at the top exception, so
         * exactly the most common failure (an unreachable server)
         * fell through to the raw-text branch and was shown to
         * the user verbatim (owner screenshot, 2026-11-21). Raw
         * passthrough remains ONLY for messages nothing here
         * recognizes as transport failures — those are the
         * server's own words (a refused folder, a quota), which
         * the user is meant to read. */
        fun friendlyError(e: Exception): String {
            val msg = e.message ?: ""
            val chain = generateSequence(e as Throwable) { it.cause }.toList()
            val chainText = chain.joinToString("\n") { it.message ?: "" }
            return when {
                chainText.contains("AUTHENTICATIONFAILED", ignoreCase = true) ||
                    chainText.contains("Invalid credentials", ignoreCase = true) ||
                    chainText.contains("authentication failed", ignoreCase = true) ->
                    "The mail server refused that address or password. Check both and try again."
                chainText.contains("pinning failure", ignoreCase = true) ||
                    chain.any { it is java.security.cert.CertificateException } ->
                    "The mail server's security certificate does not match the expected Sentinel Mail anchors. Nothing was sent. This needs attention before mail can be trusted."
                chain.any { it is java.net.UnknownHostException } ->
                    "The mail server could not be reached (no connection, or the server name did not resolve)."
                chain.any { it is java.net.ConnectException } ||
                    chainText.contains("Couldn't connect to host", ignoreCase = true) ||
                    chainText.contains("Connection refused", ignoreCase = true) ->
                    "The mail server could not be reached. Check your connection and try again."
                chain.any { it is java.net.SocketTimeoutException } ->
                    "The mail server took too long to answer. Try again in a moment."
                chain.any { it is javax.net.ssl.SSLException } ->
                    "A secure connection to the mail server could not be established. Nothing was sent. Try again in a moment."
                msg.isNotBlank() -> msg
                else -> "Something went wrong talking to the mail server. Try again."
            }
        }
    }
}
