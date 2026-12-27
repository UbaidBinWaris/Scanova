package app.scanova.core.data.di

import android.content.Context
import android.os.SystemClock
import app.scanova.core.common.coroutines.AppDispatchers
import app.scanova.core.common.coroutines.ApplicationScope
import app.scanova.core.common.result.map
import app.scanova.core.common.util.TimeSource
import app.scanova.core.data.auth.AccountDeletion
import app.scanova.core.data.auth.AccountDeletionImpl
import app.scanova.core.data.auth.AccountDocuments
import app.scanova.core.data.auth.AccountEnd
import app.scanova.core.data.auth.AuthRepository
import app.scanova.core.data.backup.BackupRepository
import app.scanova.core.data.auth.AuthRepositoryImpl
import app.scanova.core.data.auth.DeviceInfoProvider
import app.scanova.core.data.auth.LocalAccountDocuments
import app.scanova.core.data.documents.DocumentEditor
import app.scanova.core.data.documents.DocumentEditorImpl
import app.scanova.core.data.documents.DocumentRepository
import app.scanova.core.data.documents.DocumentRepositoryImpl
import app.scanova.core.data.export.ArchiveExporter
import app.scanova.core.data.forms.AndroidPdfForms
import app.scanova.core.data.forms.PdfForms
import app.scanova.core.data.pairing.PairingRepository
import app.scanova.core.data.pairing.PairingRepositoryImpl
import app.scanova.core.data.scan.ScanRepository
import app.scanova.core.data.scan.ScanRepositoryImpl
import app.scanova.core.data.privacy.PrivateAccess
import app.scanova.core.data.reminders.ReminderNotifier
import app.scanova.core.data.reminders.Reminders
import app.scanova.core.data.reminders.WorkManagerReminderAlarm
import app.scanova.core.data.settings.SettingsRepository
import app.scanova.core.data.settings.SettingsRepositoryImpl
import app.scanova.core.data.sharing.SharingRepository
import app.scanova.core.data.sharing.SharingRepositoryImpl
import app.scanova.core.data.signature.EncryptedSignatureStore
import app.scanova.core.data.signature.SignatureStore
import app.scanova.core.data.storage.DocumentFiles
import app.scanova.core.data.storage.ExportFiles
import app.scanova.core.data.storage.LocalDataCleaner
import app.scanova.core.data.sync.RemoteSyncApi
import app.scanova.core.data.sync.RoomSyncStore
import app.scanova.core.data.sync.SyncEngine
import app.scanova.core.data.sync.EncryptedSyncFiles
import app.scanova.core.data.sync.PagePusher
import app.scanova.core.data.sync.PageRestorer
import app.scanova.core.data.sync.RenderedPdfImages
import app.scanova.core.data.sync.WrittenPdfImages
import app.scanova.core.data.sync.SyncRunner
import app.scanova.core.data.update.AppUpdater
import app.scanova.core.data.sync.SyncScheduler
import app.scanova.core.data.sync.WorkManagerSyncScheduler
import app.scanova.core.database.ScanovaDatabase
import app.scanova.core.database.dao.DocumentDao
import app.scanova.core.database.dao.ReminderDao
import app.scanova.core.database.dao.SyncMetaDao
import app.scanova.core.database.dao.TextIndexDao
import app.scanova.core.data.indexing.IndexingSyncScheduler
import app.scanova.core.data.serverai.RemoteServerAiApi
import app.scanova.core.data.serverai.PageCleanupRepository
import app.scanova.core.data.serverai.PageCleanupRepositoryImpl
import app.scanova.core.data.serverai.ServerAiRepository
import app.scanova.core.data.serverai.ServerAiRepositoryImpl
import app.scanova.core.data.indexing.TextIndexScheduler
import app.scanova.core.data.indexing.TextIndexer
import app.scanova.core.data.indexing.WorkManagerTextIndexScheduler
import app.scanova.core.data.indexing.encryptedPageImages
import app.scanova.core.data.indexing.onDeviceText
import app.scanova.core.ml.text.PageReader
import app.scanova.core.network.ScanovaRemote
import app.scanova.core.network.ServerConfigStore
import app.scanova.core.network.auth.SessionEvents
import app.scanova.core.network.tls.CaCertificateFetcher
import app.scanova.core.security.LocalVault
import app.scanova.core.security.file.EncryptedFileStore
import app.scanova.core.security.store.EncryptedKeyValueStore
import app.scanova.core.security.store.TokenStore
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.time.Duration
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first

@Module
@InstallIn(SingletonComponent::class)
internal object DataModule {

    @Provides
    @Singleton
    fun provideSyncScheduler(@ApplicationContext context: Context, textIndex: TextIndexScheduler): SyncScheduler =
        // Every change that can leave a page without text (scan, import, merge, split, edit, restore)
        // already asks for a sync, so this one wrapper is where background text indexing is triggered.
        IndexingSyncScheduler(WorkManagerSyncScheduler(context), textIndex)

    @Provides
    @Singleton
    fun provideExportFiles(@ApplicationContext context: Context): ExportFiles = ExportFiles(context)

    @Provides
    @Singleton
    fun provideDocumentFiles(
        dao: DocumentDao,
        files: EncryptedFileStore,
        dispatchers: AppDispatchers,
    ): DocumentFiles = DocumentFiles(dao, files, dispatchers)

    @Provides
    @Singleton
    fun provideLocalDataCleaner(
        @ApplicationContext context: Context,
        database: ScanovaDatabase,
        vault: LocalVault,
        syncScheduler: SyncScheduler,
        exports: ExportFiles,
        dispatchers: AppDispatchers,
        syncRunner: SyncRunner,
        signatures: SignatureStore,
        reminders: Reminders,
    ): LocalDataCleaner = LocalDataCleaner(
        context, database, vault, syncScheduler, exports, dispatchers, syncRunner, signatures, reminders,
    )

    /** The app provides the [ReminderNotifier]. */
    @Provides
    @Singleton
    fun provideReminders(
        @ApplicationContext context: Context,
        dao: ReminderDao,
        notifier: ReminderNotifier,
        clock: TimeSource,
        settings: SettingsRepository,
    ): Reminders = Reminders(
        dao = dao,
        notifier = notifier,
        alarm = WorkManagerReminderAlarm(context),
        clock = clock,
        appLocked = { settings.settings.first().appLockEnabled },
    )

    @Provides
    @Singleton
    fun provideSignatureStore(values: EncryptedKeyValueStore, dispatchers: AppDispatchers): SignatureStore =
        EncryptedSignatureStore(values, dispatchers)

    @Provides
    @Singleton
    fun provideAppUpdater(
        @ApplicationContext context: Context,
        remote: ScanovaRemote,
        values: EncryptedKeyValueStore,
        dispatchers: AppDispatchers,
    ): AppUpdater = AppUpdater(context, remote, values, dispatchers)

    @Provides
    @Singleton
    fun provideSyncRunner(
        dao: DocumentDao,
        metaDao: SyncMetaDao,
        documentFiles: DocumentFiles,
        files: EncryptedFileStore,
        remote: ScanovaRemote,
        clock: TimeSource,
        values: EncryptedKeyValueStore,
        reminders: Reminders,
    ): SyncRunner {
        val syncFiles = EncryptedSyncFiles(files)
        val store = RoomSyncStore(dao, metaDao, documentFiles, syncFiles, clock)
        val api = RemoteSyncApi(remote)
        return SyncRunner(
            SyncEngine(
                store = store,
                api = api,
                files = syncFiles,
                pages = PagePusher(store, api, syncFiles),
                // Page images come straight out of the app's own PDFs; other PDFs are drawn (Android 11+).
                restorer = PageRestorer(store, api, syncFiles, sources = listOf(WrittenPdfImages, RenderedPdfImages())),
            ),
            // Record when a backup last finished completely (Settings and the library show it).
            onComplete = { values.put(BackupRepository.KEY_LAST_BACKUP, clock.now().toEpochMilli().toString()) },
            // Reminders may have been set, changed or settled on another device.
            afterRun = reminders::refresh,
        )
    }

    @Provides
    @Singleton
    fun provideBackupRepository(
        tokenStore: TokenStore,
        values: EncryptedKeyValueStore,
        documents: DocumentRepository,
        syncScheduler: SyncScheduler,
    ): BackupRepository = BackupRepository(tokenStore, values, documents, syncScheduler)

    @Provides
    @Singleton
    fun providePairingRepository(
        configStore: ServerConfigStore,
        values: EncryptedKeyValueStore,
        tokenStore: TokenStore,
        remote: ScanovaRemote,
        caFetcher: CaCertificateFetcher,
        cleaner: LocalDataCleaner,
        dispatchers: AppDispatchers,
    ): PairingRepository =
        PairingRepositoryImpl(configStore, values, tokenStore, remote, caFetcher, cleaner, dispatchers)

    @Provides
    @Singleton
    fun provideAccountDocuments(
        dao: DocumentDao,
        metaDao: SyncMetaDao,
        files: EncryptedFileStore,
        documentFiles: DocumentFiles,
        documents: DocumentRepository,
        syncRunner: SyncRunner,
        cleaner: LocalDataCleaner,
        reminders: Reminders,
        dispatchers: AppDispatchers,
    ): AccountDocuments = LocalAccountDocuments(
        dao, metaDao, files, documentFiles, documents, syncRunner, cleaner, reminders, dispatchers,
    )

    @Provides
    @Singleton
    fun provideAccountEnd(
        values: EncryptedKeyValueStore,
        documents: AccountDocuments,
        syncScheduler: SyncScheduler,
    ): AccountEnd = AccountEnd(values, documents, syncScheduler)

    @Provides
    @Singleton
    fun provideAccountDeletion(
        remote: ScanovaRemote,
        tokenStore: TokenStore,
        accountEnd: AccountEnd,
        documents: AccountDocuments,
        syncScheduler: SyncScheduler,
        dispatchers: AppDispatchers,
    ): AccountDeletion = AccountDeletionImpl(
        askServer = { password -> remote.deleteAccount(password).map { } },
        tokenStore = tokenStore,
        accountEnd = accountEnd,
        documents = documents,
        syncScheduler = syncScheduler,
        dispatchers = dispatchers,
    )

    @Provides
    @Singleton
    fun provideAuthRepository(
        @ApplicationContext context: Context,
        remote: ScanovaRemote,
        tokenStore: TokenStore,
        values: EncryptedKeyValueStore,
        cleaner: LocalDataCleaner,
        syncScheduler: SyncScheduler,
        accountEnd: AccountEnd,
        dispatchers: AppDispatchers,
        sessionEvents: SessionEvents,
        @ApplicationScope scope: CoroutineScope,
    ): AuthRepository = AuthRepositoryImpl(
        remote = remote,
        tokenStore = tokenStore,
        values = values,
        deviceInfo = DeviceInfoProvider(context),
        cleaner = cleaner,
        syncScheduler = syncScheduler,
        accountEnd = accountEnd,
        dispatchers = dispatchers,
        sessionEvents = sessionEvents,
        scope = scope,
    )

    /** Links and shared folders (§5.6). */
    @Provides
    @Singleton
    fun provideSharingRepository(
        remote: ScanovaRemote,
        documents: DocumentRepository,
        auth: AuthRepository,
        pairing: PairingRepository,
        dispatchers: AppDispatchers,
        @ApplicationScope scope: CoroutineScope,
    ): SharingRepository = SharingRepositoryImpl(remote, documents, auth, pairing, dispatchers, scope)

    /** The owner's server AI switch (§11.8). */
    @Provides
    @Singleton
    fun provideServerAiRepository(
        remote: ScanovaRemote,
        auth: AuthRepository,
        dispatchers: AppDispatchers,
    ): ServerAiRepository = ServerAiRepositoryImpl(RemoteServerAiApi(remote), auth.authState, dispatchers)

    @Provides
    @Singleton
    fun providePageCleanupRepository(
        remote: ScanovaRemote,
        serverAi: ServerAiRepository,
        dispatchers: AppDispatchers,
    ): PageCleanupRepository = PageCleanupRepositoryImpl(remote, serverAi, dispatchers)

    @Provides
    @Singleton
    fun provideDocumentRepository(
        dao: DocumentDao,
        files: EncryptedFileStore,
        documentFiles: DocumentFiles,
        exports: ExportFiles,
        remote: ScanovaRemote,
        syncScheduler: SyncScheduler,
        syncRunner: SyncRunner,
        dispatchers: AppDispatchers,
        clock: TimeSource,
        reminders: Reminders,
    ): DocumentRepository = DocumentRepositoryImpl(
        dao, files, documentFiles, exports, remote, syncScheduler, syncRunner, dispatchers, clock, reminders,
    )

    @Provides
    @Singleton
    fun providePrivateAccess(): PrivateAccess = PrivateAccess { Duration.ofMillis(SystemClock.elapsedRealtime()) }

    @Provides
    @Singleton
    fun provideArchiveExporter(
        documents: DocumentRepository,
        dispatchers: AppDispatchers,
        clock: TimeSource,
    ): ArchiveExporter = ArchiveExporter(
        documents = { withPrivate ->
            val open = documents.observeDocuments(query = "").first()
            if (withPrivate) open + documents.observePrivateDocuments(query = "").first() else open
        },
        readPdf = { id, block -> documents.readPdf(id, block) },
        dispatchers = dispatchers,
        clock = clock,
    )

    @Provides
    @Singleton
    fun provideScanRepository(
        dao: DocumentDao,
        files: EncryptedFileStore,
        syncScheduler: SyncScheduler,
        dispatchers: AppDispatchers,
        clock: TimeSource,
    ): ScanRepository = ScanRepositoryImpl(dao, files, syncScheduler, dispatchers, clock)

    @Provides
    @Singleton
    fun provideDocumentEditor(
        dao: DocumentDao,
        files: EncryptedFileStore,
        syncRunner: SyncRunner,
        syncScheduler: SyncScheduler,
        dispatchers: AppDispatchers,
        clock: TimeSource,
    ): DocumentEditor = DocumentEditorImpl(dao, files, syncRunner, syncScheduler, dispatchers, clock)

    @Provides
    @Singleton
    fun providePdfForms(): PdfForms = AndroidPdfForms

    @Provides
    @Singleton
    fun provideSettingsRepository(
        values: EncryptedKeyValueStore,
        dispatchers: AppDispatchers,
    ): SettingsRepository = SettingsRepositoryImpl(values, dispatchers)

    // ── Background text indexing (on-device text, type and title) ───────

    @Provides
    @Singleton
    fun provideTextIndexScheduler(@ApplicationContext context: Context): TextIndexScheduler =
        WorkManagerTextIndexScheduler(context)

    @Provides
    @Singleton
    fun provideTextIndexer(
        dao: TextIndexDao,
        files: EncryptedFileStore,
        reader: PageReader,
        syncScheduler: SyncScheduler,
        dispatchers: AppDispatchers,
        clock: TimeSource,
    ): TextIndexer = TextIndexer(
        dao = dao,
        images = encryptedPageImages(files, dispatchers),
        reader = onDeviceText(reader, dispatchers),
        syncScheduler = syncScheduler,
        clock = clock,
    )
}
