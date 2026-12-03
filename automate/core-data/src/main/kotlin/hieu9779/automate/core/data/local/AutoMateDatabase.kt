package hieu9779.automate.core.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import hieu9779.automate.core.data.local.converter.ActionResultListConverter
import hieu9779.automate.core.data.local.converter.Converters
import hieu9779.automate.core.data.local.dao.ExecutionLogDao
import hieu9779.automate.core.data.local.dao.ExecutionRecordDao
import hieu9779.automate.core.data.local.dao.MacroDao
import hieu9779.automate.core.data.local.dao.MacroGroupDao
import hieu9779.automate.core.data.local.dao.TemplateDao
import hieu9779.automate.core.data.local.entity.ExecutionLogEntity
import hieu9779.automate.core.data.local.entity.ExecutionRecordEntity
import hieu9779.automate.core.data.local.entity.MacroEntity
import hieu9779.automate.core.data.local.entity.MacroGroupEntity
import hieu9779.automate.core.data.local.entity.TemplateEntity

@Database(
    entities = [
        MacroEntity::class, 
        TemplateEntity::class, 
        ExecutionRecordEntity::class, 
        MacroGroupEntity::class,
        ExecutionLogEntity::class
    ],
    version = 16,
    exportSchema = true
)
@TypeConverters(Converters::class, ActionResultListConverter::class)
abstract class AutoMateDatabase : RoomDatabase() {
    abstract fun macroDao(): MacroDao
    abstract fun templateDao(): TemplateDao
    abstract fun executionRecordDao(): ExecutionRecordDao
    abstract fun macroGroupDao(): MacroGroupDao
    abstract fun executionLogDao(): ExecutionLogDao
}
