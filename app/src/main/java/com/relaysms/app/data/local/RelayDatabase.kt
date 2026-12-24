package com.relaysms.app.data.local

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import androidx.room.Update
import com.relaysms.app.data.model.ConversationEntity
import com.relaysms.app.data.model.ForwardStatus
import com.relaysms.app.data.model.ForwardingLogEntity
import com.relaysms.app.data.model.MessageDirection
import com.relaysms.app.data.model.MessageEntity
import com.relaysms.app.data.model.MessageStatus
import com.relaysms.app.data.model.MonitoredConversationEntity
import com.relaysms.app.data.model.ProcessedFingerprintEntity
import com.relaysms.app.data.model.RegexRuleEntity
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

class RelayTypeConverters {
    @TypeConverter fun fromDirection(v: MessageDirection): String = v.name
    @TypeConverter fun toDirection(v: String): MessageDirection = MessageDirection.valueOf(v)

    @TypeConverter fun fromMsgStatus(v: MessageStatus): String = v.name
    @TypeConverter fun toMsgStatus(v: String): MessageStatus = MessageStatus.valueOf(v)

    @TypeConverter fun fromForwardStatus(v: ForwardStatus): String = v.name
    @TypeConverter fun toForwardStatus(v: String): ForwardStatus = ForwardStatus.valueOf(v)
}

@Dao
interface ConversationDao {
    @Query("SELECT * FROM conversations ORDER BY lastTimestamp DESC")
    fun observeAll(): Flow<List<ConversationEntity>>

    @Query("SELECT * FROM conversations WHERE address LIKE '%' || :query || '%' OR contactName LIKE '%' || :query || '%' OR lastMessagePreview LIKE '%' || :query || '%' ORDER BY lastTimestamp DESC")
    fun search(query: String): Flow<List<ConversationEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(conversation: ConversationEntity)

    @Query("UPDATE conversations SET unreadCount = 0 WHERE address = :address")
    suspend fun markRead(address: String)

    @Query("DELETE FROM conversations WHERE address = :address")
    suspend fun deleteByAddress(address: String)
}

@Dao
interface MessageDao {
    @Query("SELECT * FROM messages WHERE address = :address ORDER BY timestamp ASC")
    fun observeByAddress(address: String): Flow<List<MessageEntity>>

    @Query("SELECT * FROM messages WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): MessageEntity?

    @Query("SELECT COUNT(*) FROM messages WHERE telephonyId = :telephonyId")
    suspend fun countByTelephonyId(telephonyId: Long): Int

    @Query("SELECT COUNT(*) FROM messages WHERE address = :address AND timestamp = :timestamp AND body = :body AND direction = :direction")
    suspend fun countComposite(address: String, timestamp: Long, body: String, direction: MessageDirection): Int

    @Query("SELECT * FROM messages WHERE address = :address ORDER BY timestamp DESC LIMIT 1")
    suspend fun getLatestForAddress(address: String): MessageEntity?

    @Query("SELECT * FROM messages WHERE body LIKE '%' || :query || '%' OR address LIKE '%' || :query || '%' ORDER BY timestamp DESC")
    fun searchMessages(query: String): Flow<List<MessageEntity>>

    @Insert
    suspend fun insert(message: MessageEntity): Long

    @Update
    suspend fun update(message: MessageEntity)

    @Query("UPDATE messages SET status = :status, statusDetail = :detail, statusUpdatedAt = :updatedAt WHERE id = :id")
    suspend fun updateStatusWithDetail(id: Long, status: MessageStatus, detail: String?, updatedAt: Long = System.currentTimeMillis())

    @Query("UPDATE messages SET status = :status WHERE id = :id")
    suspend fun updateStatus(id: Long, status: MessageStatus)

    @Query("DELETE FROM messages WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM messages WHERE address = :address")
    suspend fun deleteByAddress(address: String)
}

@Dao
interface RegexRuleDao {
    @Query("SELECT * FROM regex_rules ORDER BY priority ASC, updatedAt DESC")
    fun observeAll(): Flow<List<RegexRuleEntity>>

    @Query("SELECT * FROM regex_rules ORDER BY priority ASC, updatedAt DESC")
    suspend fun getAllList(): List<RegexRuleEntity>

    @Query("SELECT * FROM regex_rules WHERE enabled = 1 ORDER BY priority ASC, updatedAt DESC")
    suspend fun getEnabledRules(): List<RegexRuleEntity>

    @Query("SELECT * FROM regex_rules WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): RegexRuleEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(rule: RegexRuleEntity)

    @Query("UPDATE regex_rules SET enabled = :enabled, updatedAt = :updatedAt WHERE id = :id")
    suspend fun setEnabled(id: String, enabled: Boolean, updatedAt: Long = System.currentTimeMillis())

    @Query("DELETE FROM regex_rules WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Dao
interface ForwardingLogDao {
    @Query("SELECT * FROM forwarding_logs ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<ForwardingLogEntity>>

    @Query("SELECT * FROM forwarding_logs WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): ForwardingLogEntity?

    @Query("SELECT * FROM forwarding_logs WHERE status IN ('PENDING', 'RETRYING')")
    suspend fun getRetryable(): List<ForwardingLogEntity>

    @Insert
    suspend fun insert(log: ForwardingLogEntity): Long

    @Update
    suspend fun update(log: ForwardingLogEntity)

    @Query("DELETE FROM forwarding_logs")
    suspend fun clearAll()
}

@Dao
interface FingerprintDao {
    @Query("SELECT * FROM processed_fingerprints WHERE hash = :hash AND createdAt >= :since LIMIT 1")
    suspend fun findRecent(hash: String, since: Long): ProcessedFingerprintEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: ProcessedFingerprintEntity)

    @Query("DELETE FROM processed_fingerprints WHERE createdAt < :before")
    suspend fun pruneOlderThan(before: Long)
}

@Dao
interface MonitoredConversationDao {
    @Query("SELECT * FROM monitored_conversations ORDER BY enabled DESC, updatedAt DESC")
    fun observeAll(): Flow<List<MonitoredConversationEntity>>

    @Query("SELECT * FROM monitored_conversations WHERE enabled = 1 ORDER BY updatedAt DESC")
    fun observeEnabled(): Flow<List<MonitoredConversationEntity>>

    @Query("SELECT enabled FROM monitored_conversations WHERE normalizedAddress = :normalizedAddress LIMIT 1")
    suspend fun isEnabled(normalizedAddress: String): Boolean?

    @Query("SELECT enabled FROM monitored_conversations WHERE normalizedAddress = :normalizedAddress LIMIT 1")
    fun observeIsEnabled(normalizedAddress: String): Flow<Boolean?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entry: MonitoredConversationEntity)

    @Query("UPDATE monitored_conversations SET enabled = 0, updatedAt = :updatedAt")
    suspend fun disableAll(updatedAt: Long = System.currentTimeMillis())

    @Query("DELETE FROM monitored_conversations WHERE normalizedAddress = :normalizedAddress")
    suspend fun deleteByAddress(normalizedAddress: String)
}

@Database(
    entities = [
        ConversationEntity::class,
        MonitoredConversationEntity::class,
        MessageEntity::class,
        RegexRuleEntity::class,
        ForwardingLogEntity::class,
        ProcessedFingerprintEntity::class
    ],
    version = 3,
    exportSchema = true
)
@TypeConverters(RelayTypeConverters::class)
abstract class RelayDatabase : RoomDatabase() {
    abstract fun conversationDao(): ConversationDao
    abstract fun monitoredConversationDao(): MonitoredConversationDao
    abstract fun messageDao(): MessageDao
    abstract fun regexRuleDao(): RegexRuleDao
    abstract fun forwardingLogDao(): ForwardingLogDao
    abstract fun fingerprintDao(): FingerprintDao

    companion object {
        @Volatile
        private var INSTANCE: RelayDatabase? = null

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS monitored_conversations (
                        normalizedAddress TEXT NOT NULL PRIMARY KEY,
                        displayAddress TEXT NOT NULL,
                        contactName TEXT,
                        enabled INTEGER NOT NULL DEFAULT 0,
                        updatedAt INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE messages ADD COLUMN expectedParts INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE messages ADD COLUMN sentParts INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE messages ADD COLUMN deliveredParts INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE messages ADD COLUMN statusDetail TEXT")
                db.execSQL("ALTER TABLE messages ADD COLUMN statusUpdatedAt INTEGER NOT NULL DEFAULT 0")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_messages_telephonyId ON messages (telephonyId)")
            }
        }

        fun getInstance(context: Context): RelayDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    RelayDatabase::class.java,
                    "relay_sms.db"
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
