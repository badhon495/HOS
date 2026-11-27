package com.hos.app.core.database

object Seed {
    val categories = listOf(
        Category(name = "Food", emoji = "food", color = 1, type = TxnType.EXPENSE, sortOrder = 0),
        Category(name = "Transport", emoji = "transport", color = 5, type = TxnType.EXPENSE, sortOrder = 1),
        Category(name = "Shopping", emoji = "shopping", color = 7, type = TxnType.EXPENSE, sortOrder = 2),
        Category(name = "Bills", emoji = "bills", color = 3, type = TxnType.EXPENSE, sortOrder = 3),
        Category(name = "Rent", emoji = "home", color = 9, type = TxnType.EXPENSE, sortOrder = 4),
        Category(name = "Health", emoji = "health", color = 0, type = TxnType.EXPENSE, sortOrder = 5),
        Category(name = "Education", emoji = "education", color = 6, type = TxnType.EXPENSE, sortOrder = 6),
        Category(name = "Fun", emoji = "movies", color = 8, type = TxnType.EXPENSE, sortOrder = 7),
        Category(name = "Family", emoji = "family", color = 2, type = TxnType.EXPENSE, sortOrder = 8),
        Category(name = "Other", emoji = "other", color = 10, type = TxnType.EXPENSE, sortOrder = 9),
        Category(name = "Salary", emoji = "cash", color = 4, type = TxnType.INCOME, sortOrder = 0),
        Category(name = "Freelance", emoji = "laptop", color = 6, type = TxnType.INCOME, sortOrder = 1),
        Category(name = "Gift", emoji = "gift", color = 8, type = TxnType.INCOME, sortOrder = 2),
        Category(name = "Other income", emoji = "coins", color = 4, type = TxnType.INCOME, sortOrder = 3),
    )
    val lists = listOf(
        TaskList(name = "Personal", emoji = "home", color = 4, sortOrder = 0),
        TaskList(name = "Work", emoji = "work", color = 5, sortOrder = 1),
    )
}
