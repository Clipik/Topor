package app.topor.data

import app.topor.core.domain.DictEntry
import app.topor.core.domain.normalize
import app.topor.core.llm.LlmClient
import app.topor.core.llm.LlmResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext

/**
 * Catches up on expenses that were saved without a category (no network or no API key at the time).
 * Runs quietly; the first failure ends the pass so a dead connection is not hammered.
 */
class Resolver(private val repo: Repository) {
    private val lock = Mutex()

    suspend fun run() {
        if (!lock.tryLock()) return
        try {
            val config = repo.settings.llm.first() ?: return
            val client = LlmClient(config)
            val unresolved = repo.expenses.first().filter { !it.resolved }
            for (e in unresolved) {
                val dictionary = repo.dictionary.first()
                // Something learned since then may already answer it.
                val known = dictionary.resolve(e.title)
                if (known != null) {
                    repo.updateExpense(
                        e.copy(item = known.item, category = known.category, resolved = true, suggestedLife = known.lifeMonths.takeIf { e.lifeMonths == null }),
                    )
                    continue
                }
                val result = withContext(Dispatchers.IO) { client.classify(e.title, dictionary.items) }
                val c = (result as? LlmResult.Ok)?.value ?: return
                repo.updateExpense(
                    e.copy(item = c.item, category = c.category, resolved = true, suggestedLife = c.lifeMonths.takeIf { e.lifeMonths == null }),
                )
                repo.learn(DictEntry(normalize(e.title), c.item, c.category, c.lifeMonths))
            }
        } finally {
            lock.unlock()
        }
    }
}
