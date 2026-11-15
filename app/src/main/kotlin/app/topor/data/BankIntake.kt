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
 * when the model is missing or fails, the text waits in the inbox for the user.
 */
class BankIntake(
    private val repo: Repository,
    private val resolver: Resolver,
    private val llm: suspend () -> LlmClient?,
) {
    suspend fun handle(bank: Bank, source: SpendSource, text: String, time: LocalDateTime) {
        when (val parsed = parseBankMessage(bank, text, time)) {
            BankParse.NotSpend -> return
            is BankParse.Spend -> repo.intake(parsed.spend, source, text)
            BankParse.Unknown -> {
                val client = llm()
                val read = client?.let { withContext(Dispatchers.IO) { it.readBankMessage(bank, text, time) } }
                when (read) {
                    is LlmResult.Ok -> read.value?.let { repo.intake(it, source, text) } ?: return
                    is LlmResult.Fail, null -> repo.intakeUnparsed(bank, source, text, time)
                }
            }
        }
        repo.background.launch { resolver.run() }
    }
}
