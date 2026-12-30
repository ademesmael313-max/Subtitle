package com.qal.data

import android.content.Context
import androidx.room.Room
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import com.qal.model.FakeTranscriber
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DataModule {

    @Provides
    @Singleton
    fun database(@ApplicationContext context: Context): QalDatabase =
        Room.databaseBuilder(context, QalDatabase::class.java, DATABASE_NAME)
            // A missing migration must never wipe a creator's edits silently.
            .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
            .fallbackToDestructiveMigration(false)
            .build()

    @Provides
    fun projectDao(database: QalDatabase): ProjectDao = database.projectDao()

    @Provides
    fun captionDao(database: QalDatabase): CaptionDao = database.captionDao()

    @Provides
    fun editorStateDao(database: QalDatabase): EditorStateDao = database.editorStateDao()

    @Provides
    @Singleton
    fun projectRepository(repository: RoomProjectRepository): ProjectRepository = repository

    @Provides
    @Singleton
    fun settingsRepository(repository: SettingsRepository): SettingsRepository = repository

    /**
     * The stand-in transcriber. Phase 5 replaces this binding with a real
     * `TranscriptionProvider` implementation; the editor only ever sees the
     * captions it produces, so nothing downstream changes.
     */
    @Provides
    @Singleton
    fun fakeTranscriber(): FakeTranscriber = FakeTranscriber()

    private const val DATABASE_NAME = "qal.db"
}
