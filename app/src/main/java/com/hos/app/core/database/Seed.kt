package com.hos.app.core.database

object Seed {
    val categories = listOf(
        Category(name = "Food", emoji = "🍚", color = 1, type = TxnType.EXPENSE, sortOrder = 0),
        Category(name = "Transport", emoji = "🚌", color = 5, type = TxnType.EXPENSE, sortOrder = 1),
        Category(name = "Shopping", emoji = "🛍️", color = 7, type = TxnType.EXPENSE, sortOrder = 2),
        Category(name = "Bills", emoji = "💡", color = 3, type = TxnType.EXPENSE, sortOrder = 3),
        Category(name = "Rent", emoji = "🏠", color = 9, type = TxnType.EXPENSE, sortOrder = 4),
        Category(name = "Health", emoji = "💊", color = 0, type = TxnType.EXPENSE, sortOrder = 5),
        Category(name = "Education", emoji = "📚", color = 6, type = TxnType.EXPENSE, sortOrder = 6),
        Category(name = "Fun", emoji = "🎬", color = 8, type = TxnType.EXPENSE, sortOrder = 7),
        Category(name = "Family", emoji = "👪", color = 2, type = TxnType.EXPENSE, sortOrder = 8),
        Category(name = "Other", emoji = "📦", color = 10, type = TxnType.EXPENSE, sortOrder = 9),
        Category(name = "Salary", emoji = "💼", color = 4, type = TxnType.INCOME, sortOrder = 0),
        Category(name = "Freelance", emoji = "💻", color = 6, type = TxnType.INCOME, sortOrder = 1),
        Category(name = "Gift", emoji = "🎁", color = 8, type = TxnType.INCOME, sortOrder = 2),
        Category(name = "Other income", emoji = "💰", color = 4, type = TxnType.INCOME, sortOrder = 3),
    )
    val lists = listOf(
        TaskList(name = "Personal", emoji = "🏡", color = 4, sortOrder = 0),
        TaskList(name = "Work", emoji = "💼", color = 5, sortOrder = 1),
    )
}
