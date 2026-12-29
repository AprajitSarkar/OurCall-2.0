package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Persistent on-device Room database (version 4) with strictly non-destructive
 * migrations so APK upgrades always preserve friends, call history, and chats.
 */
@Database(
    entities = [
        LocalProfileEntity::class,
        FriendEntity::class,
        CallRecordEntity::class,
        ChatMessageEntity::class
    ],
    version = 8,
    exportSchema = false
)
abstract class PulseCallDatabase : RoomDatabase() {
    abstract fun pulseCallDao(): PulseCallDao

    companion object {
        @Volatile
        private var INSTANCE: PulseCallDatabase? = null

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE friends ADD COLUMN isFavorite INTEGER NOT NULL DEFAULT 0")
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `chat_messages` (
                        `messageId` TEXT NOT NULL,
                        `peerDeviceId` TEXT NOT NULL,
                        `senderDeviceId` TEXT NOT NULL,
                        `isOutgoing` INTEGER NOT NULL,
                        `messageType` TEXT NOT NULL,
                        `textContent` TEXT NOT NULL,
                        `mediaPath` TEXT,
                        `mediaMime` TEXT,
                        `fileName` TEXT,
                        `fileSizeBytes` INTEGER NOT NULL,
                        `durationSeconds` INTEGER NOT NULL,
                        `isViewOnce` INTEGER NOT NULL,
                        `isViewed` INTEGER NOT NULL,
                        `deliveryStatus` TEXT NOT NULL,
                        `isUnread` INTEGER NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `callType` TEXT,
                        `callEndAt` INTEGER NOT NULL,
                        PRIMARY KEY(`messageId`)
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_chat_messages_peerDeviceId_createdAt` ON `chat_messages` (`peerDeviceId`, `createdAt`)"
                )
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE friends ADD COLUMN pairingSource TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE chat_messages ADD COLUMN isVoiceNote INTEGER NOT NULL DEFAULT 0")
            }
        }

        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE chat_messages ADD COLUMN viewOnceDurationSeconds INTEGER NOT NULL DEFAULT 0")
            }
        }

        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE chat_messages ADD COLUMN replyToMessageId TEXT")
                db.execSQL("ALTER TABLE chat_messages ADD COLUMN replyToSender TEXT")
                db.execSQL("ALTER TABLE chat_messages ADD COLUMN replyToPreview TEXT")
            }
        }

        val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE chat_messages ADD COLUMN reactionsJson TEXT")
            }
        }

        fun getInstance(context: Context): PulseCallDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    PulseCallDatabase::class.java,
                    "pulsecall_local.db"
                )
                    .addMigrations(
                        MIGRATION_1_2,
                        MIGRATION_2_3,
                        MIGRATION_3_4,
                        MIGRATION_4_5,
                        MIGRATION_5_6,
                        MIGRATION_6_7,
                        MIGRATION_7_8
                    )
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
