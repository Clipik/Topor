package app.topor.core.domain

private data class RepeatKey(val item: String, val amount: Double, val currency: Currency)

private val Expense.repeatKey get() = RepeatKey(item, amount, currency)

private val newestFirst = compareByDescending<Expense> { it.date }.thenByDescending { it.id }

/**
 * The habitual expense for this exact amount and currency: the title of the most frequent item,
 * shown only once it has happened at least twice. Ties go to the most recent.
 */
fun suggestForAmount(expenses: List<Expense>, amount: Double, currency: Currency): String? =
    expenses
        .filter { it.currency == currency && it.amount == amount && it.subItems.isEmpty() }
        .groupBy { it.item }
        .values
        .filter { it.size >= 2 }
        .map { group -> group.size to group.sortedWith(newestFirst).first() }
        .sortedWith(compareByDescending<Pair<Int, Expense>> { it.first }.then { a, b -> newestFirst.compare(a.second, b.second) })
        .firstOrNull()?.second?.title

/** Latest distinct expenses for the "repeat" sheet; receipts are not repeatable. */
fun recent(expenses: List<Expense>, limit: Int = 20): List<Expense> =
    expenses.filter { it.subItems.isEmpty() }
        .sortedWith(newestFirst)
        .distinctBy { it.repeatKey }
        .take(limit)

/** Most repeated distinct expenses, most frequent first, then most recent. */
fun frequent(expenses: List<Expense>, limit: Int = 20): List<Expense> =
    expenses.filter { it.subItems.isEmpty() }
        .groupBy { it.repeatKey }
        .values
        .map { group -> group.size to group.sortedWith(newestFirst).first() }
        .sortedWith(compareByDescending<Pair<Int, Expense>> { it.first }.then { a, b -> newestFirst.compare(a.second, b.second) })
        .take(limit)
        .map { it.second }
