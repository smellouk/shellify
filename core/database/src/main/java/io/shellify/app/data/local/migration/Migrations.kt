package io.shellify.app.data.local.migration

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "ALTER TABLE web_apps ADD COLUMN show_control_center INTEGER NOT NULL DEFAULT 1"
        )
    }
}

val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        // New columns on web_apps for notification support
        db.execSQL("ALTER TABLE web_apps ADD COLUMN notification_permission TEXT NOT NULL DEFAULT 'NOT_ASKED'")
        db.execSQL("ALTER TABLE web_apps ADD COLUMN dnd_start_hour INTEGER NOT NULL DEFAULT -1")
        db.execSQL("ALTER TABLE web_apps ADD COLUMN dnd_end_hour INTEGER NOT NULL DEFAULT -1")
        db.execSQL("ALTER TABLE web_apps ADD COLUMN background_notifications_enabled INTEGER NOT NULL DEFAULT 0")
        // New notifications table with FK to web_apps(id) with CASCADE delete
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS notifications (
                id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                app_id INTEGER NOT NULL,
                title TEXT NOT NULL,
                body TEXT,
                icon_url TEXT,
                timestamp INTEGER NOT NULL,
                is_read INTEGER NOT NULL DEFAULT 0,
                FOREIGN KEY (app_id) REFERENCES web_apps(id) ON DELETE CASCADE
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS index_notifications_app_id ON notifications(app_id)")
        db.execSQL("CREATE INDEX IF NOT EXISTS index_notifications_timestamp ON notifications(timestamp)")
    }
}

val MIGRATION_3_4 = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "ALTER TABLE web_apps ADD COLUMN swipe_to_refresh_enabled INTEGER NOT NULL DEFAULT 1"
        )
    }
}

val MIGRATION_4_5 = object : Migration(4, 5) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS network_request_logs (
                id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                app_id INTEGER NOT NULL,
                session_id TEXT NOT NULL,
                hostname TEXT NOT NULL,
                url TEXT NOT NULL,
                is_blocked INTEGER NOT NULL DEFAULT 0,
                timestamp INTEGER NOT NULL,
                FOREIGN KEY (app_id) REFERENCES web_apps(id) ON DELETE CASCADE
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS index_network_request_logs_app_id ON network_request_logs(app_id)")
        db.execSQL("CREATE INDEX IF NOT EXISTS index_network_request_logs_session_id ON network_request_logs(session_id)")
        db.execSQL("CREATE INDEX IF NOT EXISTS index_network_request_logs_timestamp ON network_request_logs(timestamp)")
    }
}

val MIGRATION_5_6 = object : Migration(5, 6) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE web_apps ADD COLUMN stealth_mode INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE web_apps ADD COLUMN cookie_auto_wipe INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE web_apps ADD COLUMN always_incognito INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE web_apps ADD COLUMN tracker_blocking_enabled INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE web_apps ADD COLUMN use_tor INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE web_apps ADD COLUMN preserve_tor_identity INTEGER NOT NULL DEFAULT 0")
    }
}

val MIGRATION_6_7 = object : Migration(6, 7) {
    override fun migrate(db: SupportSQLiteDatabase) {
        // Shared space: apps in a category with this flag on share a single isolation partition.
        db.execSQL("ALTER TABLE categories ADD COLUMN sharedSpace INTEGER NOT NULL DEFAULT 0")
    }
}

val MIGRATION_7_8 = object : Migration(7, 8) {
    override fun migrate(db: SupportSQLiteDatabase) {
        // Which certificate of Android's credential storage an app uses for which site.
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS client_certificates (
                app_id INTEGER NOT NULL,
                host TEXT NOT NULL,
                port INTEGER NOT NULL,
                alias TEXT NOT NULL,
                PRIMARY KEY (app_id, host, port),
                FOREIGN KEY (app_id) REFERENCES web_apps(id) ON DELETE CASCADE
            )
            """.trimIndent()
        )
    }
}

val MIGRATION_8_9 = object : Migration(8, 9) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE web_apps ADD COLUMN allow_http INTEGER NOT NULL DEFAULT 0")
    }
}

val MIGRATION_9_10 = object : Migration(9, 10) {
    override fun migrate(db: SupportSQLiteDatabase) {
        // The proxy of an app. Its password is only ever stored here, in the encrypted database.
        db.execSQL("ALTER TABLE web_apps ADD COLUMN custom_proxy_type TEXT NOT NULL DEFAULT 'NONE'")
        db.execSQL("ALTER TABLE web_apps ADD COLUMN custom_proxy_host TEXT")
        db.execSQL("ALTER TABLE web_apps ADD COLUMN custom_proxy_port INTEGER")
        db.execSQL("ALTER TABLE web_apps ADD COLUMN custom_proxy_username TEXT")
        db.execSQL("ALTER TABLE web_apps ADD COLUMN custom_proxy_password TEXT")
    }
}

val MIGRATION_10_11 = object : Migration(10, 11) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE web_apps ADD COLUMN background_audio_enabled INTEGER NOT NULL DEFAULT 0")
    }
}

val MIGRATION_11_12 = object : Migration(11, 12) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE web_apps ADD COLUMN text_size_percent INTEGER NOT NULL DEFAULT 100")
        db.execSQL("ALTER TABLE web_apps ADD COLUMN page_theme TEXT NOT NULL DEFAULT 'AUTO'")
        db.execSQL("ALTER TABLE web_apps ADD COLUMN picture_in_picture_enabled INTEGER NOT NULL DEFAULT 0")
    }
}
