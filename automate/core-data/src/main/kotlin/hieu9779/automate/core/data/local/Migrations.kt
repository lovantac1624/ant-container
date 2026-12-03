package hieu9779.automate.core.data.local

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

val MIGRATION_4_5 = object : Migration(4, 5) {
    override fun migrate(database: SupportSQLiteDatabase) {
        // Add loop_config column with default value
        database.execSQL(
            """
            ALTER TABLE macros 
            ADD COLUMN loop_config TEXT NOT NULL 
            DEFAULT '{"loopCount":1,"loopDelayMs":0,"stopOnError":true}'
            """.trimIndent()
        )
    }
}

val MIGRATION_5_6 = object : Migration(5, 6) {
    override fun migrate(database: SupportSQLiteDatabase) {
        // Add variables column to macros table
        database.execSQL(
            """
            ALTER TABLE macros 
            ADD COLUMN variables TEXT NOT NULL 
            DEFAULT '[]'
            """.trimIndent()
        )
        
        // Add threshold column to templates table
        database.execSQL(
            """
            ALTER TABLE templates 
            ADD COLUMN threshold REAL NOT NULL 
            DEFAULT 0.8
            """.trimIndent()
        )
        
        // Add ROI columns to templates table (nullable)
        database.execSQL("ALTER TABLE templates ADD COLUMN roi_x INTEGER")
        database.execSQL("ALTER TABLE templates ADD COLUMN roi_y INTEGER")
        database.execSQL("ALTER TABLE templates ADD COLUMN roi_width INTEGER")
        database.execSQL("ALTER TABLE templates ADD COLUMN roi_height INTEGER")
    }
}

val MIGRATION_6_7 = object : Migration(6, 7) {
    override fun migrate(database: SupportSQLiteDatabase) {
        // No schema changes - version bump only (identity hash is the same)
        // This is a no-op migration to handle version increment
    }
}

val MIGRATION_7_8 = object : Migration(7, 8) {
    override fun migrate(database: SupportSQLiteDatabase) {
        // Create macro_groups table
        database.execSQL(
            """
            CREATE TABLE IF NOT EXISTS macro_groups (
                id TEXT PRIMARY KEY NOT NULL,
                name TEXT NOT NULL,
                icon TEXT NOT NULL DEFAULT 'Folder',
                color INTEGER NOT NULL DEFAULT ${0xFF6200EE},
                description TEXT NOT NULL DEFAULT '',
                display_order INTEGER NOT NULL DEFAULT 0,
                created_at INTEGER NOT NULL,
                updated_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
        
        // Add group_id column to macros table
        database.execSQL("ALTER TABLE macros ADD COLUMN group_id TEXT DEFAULT NULL")
    }
}

/**
 * Migration 8 → 9: Group-Based Sharing Feature
 * 
 * Changes:
 * 1. macro_groups: Add 9 columns for publish/import tracking
 * 2. templates: Add group_id column
 * 
 * See: docs/features/GROUP-SHARING-ARCHITECTURE.md Section 3.1
 */
val MIGRATION_8_9 = object : Migration(8, 9) {
    override fun migrate(database: SupportSQLiteDatabase) {
        // === macro_groups table: Add publish/import tracking columns ===
        
        // Publishing status
        database.execSQL("ALTER TABLE macro_groups ADD COLUMN is_published INTEGER NOT NULL DEFAULT 0")
        database.execSQL("ALTER TABLE macro_groups ADD COLUMN published_id TEXT DEFAULT NULL")
        
        // Import source tracking
        database.execSQL("ALTER TABLE macro_groups ADD COLUMN source_group_id TEXT DEFAULT NULL")
        database.execSQL("ALTER TABLE macro_groups ADD COLUMN source_author_id TEXT DEFAULT NULL")
        database.execSQL("ALTER TABLE macro_groups ADD COLUMN source_author_name TEXT DEFAULT NULL")
        
        // Import management
        database.execSQL("ALTER TABLE macro_groups ADD COLUMN is_linked INTEGER NOT NULL DEFAULT 0")
        database.execSQL("ALTER TABLE macro_groups ADD COLUMN last_synced_version INTEGER NOT NULL DEFAULT 0")
        database.execSQL("ALTER TABLE macro_groups ADD COLUMN auto_update INTEGER NOT NULL DEFAULT 1")
        
        // Entry point for imported groups
        database.execSQL("ALTER TABLE macro_groups ADD COLUMN main_macro_id TEXT DEFAULT NULL")
        
        // === templates table: Add group association ===
        database.execSQL("ALTER TABLE templates ADD COLUMN group_id TEXT DEFAULT NULL")
    }
}

/**
 * Migration 9 → 10: Custom Threshold for Imported Groups
 * 
 * Changes:
 * 1. macro_groups: Add custom_threshold column (nullable Float)
 * 
 * This allows users to override template thresholds when running imported groups.
 * When set, this threshold takes highest priority over condition and template thresholds.
 */
val MIGRATION_9_10 = object : Migration(9, 10) {
    override fun migrate(database: SupportSQLiteDatabase) {
        database.execSQL("ALTER TABLE macro_groups ADD COLUMN custom_threshold REAL DEFAULT NULL")
    }
}

/**
 * Migration 10 → 11: Execution Failure Logging
 * 
 * Changes:
 * 1. Create execution_logs table for queueing failure logs before upload
 * 
 * Logged cases:
 * - Exception/Error: crash, timeout, accessibility service unavailable
 * - System Event: accessibility disconnect, screen off, low memory, orientation change
 */
val MIGRATION_10_11 = object : Migration(10, 11) {
    override fun migrate(database: SupportSQLiteDatabase) {
        database.execSQL(
            """
            CREATE TABLE IF NOT EXISTS execution_logs (
                id TEXT PRIMARY KEY NOT NULL,
                macro_id TEXT NOT NULL,
                macro_name TEXT NOT NULL,
                stop_reason TEXT NOT NULL,
                error_message TEXT,
                stack_trace TEXT,
                failed_action_index INTEGER,
                failed_action_name TEXT,
                total_actions INTEGER NOT NULL,
                executed_actions INTEGER NOT NULL,
                execution_time_ms INTEGER NOT NULL,
                device_model TEXT NOT NULL,
                android_version TEXT NOT NULL,
                app_version TEXT NOT NULL,
                screenshot_path TEXT,
                timestamp INTEGER NOT NULL,
                uploaded INTEGER NOT NULL DEFAULT 0,
                upload_attempts INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
        
        // Index for pending uploads query
        database.execSQL(
            "CREATE INDEX IF NOT EXISTS index_execution_logs_uploaded ON execution_logs(uploaded)"
        )
    }
}

/**
 * Migration 11 → 12: Variable Group Order Persistence
 * 
 * Changes:
 * 1. macros: Add variable_group_order column to persist group ordering
 */
val MIGRATION_11_12 = object : Migration(11, 12) {
    override fun migrate(database: SupportSQLiteDatabase) {
        database.execSQL(
            """
            ALTER TABLE macros 
            ADD COLUMN variable_group_order TEXT NOT NULL 
            DEFAULT '[]'
            """.trimIndent()
        )
    }
}

/**
 * Migration 12 → 13: Source Screen Resolution for Cross-Device Scaling
 * 
 * Changes:
 * 1. macro_groups: Add source_screen_width column (nullable, for existing groups)
 * 2. macro_groups: Add source_screen_height column (nullable, for existing groups)
 * 
 * This allows macros created on one device (e.g., phone 1280x2560) to run correctly
 * on another device with different resolution (e.g., LDPlayer emulator 720x1280)
 * by scaling coordinates proportionally.
 */
val MIGRATION_12_13 = object : Migration(12, 13) {
    override fun migrate(database: SupportSQLiteDatabase) {
        // Add source screen width column (nullable for backward compatibility)
        database.execSQL(
            "ALTER TABLE macro_groups ADD COLUMN source_screen_width INTEGER DEFAULT NULL"
        )
        // Add source screen height column (nullable for backward compatibility)
        database.execSQL(
            "ALTER TABLE macro_groups ADD COLUMN source_screen_height INTEGER DEFAULT NULL"
        )
    }
}

/**
 * Migration 13 → 14: Extra Post Delay for Imported Groups
 * 
 * Changes:
 * 1. macro_groups: Add extra_post_delay_enabled column (Boolean, default false)
 * 2. macro_groups: Add extra_post_delay column (Long in ms, default 0)
 * 
 * This allows users to add extra delay after each action when running imported groups,
 * which helps slower devices that need more time between actions.
 */
val MIGRATION_13_14 = object : Migration(13, 14) {
    override fun migrate(database: SupportSQLiteDatabase) {
        // Add toggle for enabling extra post delay
        database.execSQL(
            "ALTER TABLE macro_groups ADD COLUMN extra_post_delay_enabled INTEGER NOT NULL DEFAULT 0"
        )
        // Add extra post delay value (in milliseconds, 0-5000ms)
        database.execSQL(
            "ALTER TABLE macro_groups ADD COLUMN extra_post_delay INTEGER NOT NULL DEFAULT 0"
        )
    }
}

/**
 * Migration 14 → 15: Add triggered_by column to execution_logs.
 * Tracks if execution was triggered by FCM remote retry ("retry") or manual (null).
 */
val MIGRATION_14_15 = object : Migration(14, 15) {
    override fun migrate(database: SupportSQLiteDatabase) {
        database.execSQL(
            "ALTER TABLE execution_logs ADD COLUMN triggered_by TEXT DEFAULT NULL"
        )
    }
}

/**
 * Migration 15 → 16: Imported Group Iteration Tracking
 * 
 * Changes:
 * 1. execution_logs: Add is_imported_group_run column (Boolean)
 * 2. execution_logs: Add current_iteration column (Int, nullable)
 * 3. execution_logs: Add total_iterations column (Int, nullable)
 * 
 * For imported groups running main macro (pain point):
 * - Notify per iteration (10 loops = 10 notifications)
 * For local macros:
 * - Notify once per macro (current behavior)
 */
val MIGRATION_15_16 = object : Migration(15, 16) {
    override fun migrate(database: SupportSQLiteDatabase) {
        database.execSQL(
            "ALTER TABLE execution_logs ADD COLUMN is_imported_group_run INTEGER NOT NULL DEFAULT 0"
        )
        database.execSQL(
            "ALTER TABLE execution_logs ADD COLUMN current_iteration INTEGER DEFAULT NULL"
        )
        database.execSQL(
            "ALTER TABLE execution_logs ADD COLUMN total_iterations INTEGER DEFAULT NULL"
        )
    }
}
