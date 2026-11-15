package app.topor.data

import app.topor.core.bank.Bank
import app.topor.core.bank.BankParse
import app.topor.core.bank.SpendSource
import app.topor.core.bank.parseBankMessage
import app.topor.core.llm.LlmClient
import app.topor.core.llm.LlmResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDateTime

/**
 * The one door for bank messages, from pushes and SMS alike. Built-in rules read the text; a model is asked
 * only when they see money going out but cannot read how much. Nothing that might be a spend is lost:
 * an unread message is saved before the model is asked, and stays in the inbox if the model is missing or fails.
 */
class BankIntake(
    private val repo: Repository,
    private val resolver: Resolver,
    private val llm: suspend () -> LlmClient?,
) {
    /**
     * [onSaved] runs as soon as the message is safely stored (or known to need nothing), before any model
     * call, so an SMS receiver can let Android go without risking the message.
     */
    suspend fun handle(bank: Bank, source: SpendSource, text: String, time: LocalDateTime, onSaved: () -> Unit = {}) {
        when (val parsed = parseBankMessage(bank, text, time)) {
            BankParse.NotSpend -> return onSaved()
            is BankParse.Spend -> {
                repo.intake(parsed.spend, source, text)
                onSaved()
            }
            BankParse.Unknown -> {
                val id = repo.intakeUnparsed(bank, source, text, time)
                onSaved()
                if (id == null) return
                val client = llm() ?: return
                when (val read = withContext(Dispatchers.IO) { client.readBankMessage(bank, text, time) }) {
                    is LlmResult.Ok -> {
                        repo.dismissInbox(id)
                        read.value?.let { repo.intake(it, source, text) }
                    }
                    is LlmResult.Fail -> Unit
                }
            }
        }
        repo.background.launch { resolver.run() }
    }
}
