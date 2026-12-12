package com.expenseanalyzer.app.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import com.expenseanalyzer.app.domain.model.CategoryId

@Database(
    entities = [
        AccountEntity::class, CategoryEntity::class, ImportBatchEntity::class,
        ImportFileEntity::class, OperationEntity::class, TransferDecisionEntity::class,
    ],
    version = 1,
    exportSchema = false,
)
abstract class ExpenseDatabase : RoomDatabase() {
    abstract fun expenseDao(): ExpenseDao

    companion object {
        @Volatile
        private var instance: ExpenseDatabase? = null

        fun getInstance(context: Context): ExpenseDatabase =
            instance ?: synchronized(this) {
                instance ?: open(context, "expenses.db").also { instance = it }
            }

        fun open(context: Context, name: String): ExpenseDatabase =
            Room.databaseBuilder(context.applicationContext, ExpenseDatabase::class.java, name)
                .addCallback(object : RoomDatabase.Callback() {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        // Фиксированные коды категорий не зависят от языка интерфейса.
                        for (category in CategoryId.entries) {
                            db.execSQL(
                                "INSERT INTO categories(id, name) VALUES (?, ?)",
                                arrayOf<Any>(category.name, category.name),
                            )
                        }
                    }
                })
                .build()
    }
}
