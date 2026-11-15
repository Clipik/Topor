package app.topor.core.bank

/** Russian banks whose messages the app reads. */
enum class Bank(val title: String) {
    SBER("Сбер"),
    TBANK("Т-Банк"),
    ALFA("Альфа"),
    VTB("ВТБ"),
    GAZPROM("Газпромбанк"),
    RAIFFEISEN("Райффайзен"),
    OZON("Озон Банк"),
    YANDEX("Яндекс Банк"),
    SOVCOM("Совкомбанк"),
    BCS("БКС Банк"),
}

enum class SpendSource { PUSH, SMS }

/**
 * Android packages of the banks' apps. Only names known for sure are listed: a wrong one would read
 * some other app's notifications. Add a bank here once its package is checked on a real phone.
 */
private val PACKAGES: Map<String, Bank> = mapOf(
    "ru.sberbankmobile" to Bank.SBER,
    "com.idamob.tinkoff.android" to Bank.TBANK,
    "ru.alfabank.mobile.android" to Bank.ALFA,
    "ru.vtb24.mobilebanking.android" to Bank.VTB,
    "ru.ozon.fintech.finance" to Bank.OZON,
    // Ozon Bank also tells card spends through the main Ozon app.
    "ru.ozon.app.android" to Bank.OZON,
    "ru.bcs.bcsbank" to Bank.BCS,
)

/** SMS sender names, compared without case. */
private val SENDERS: Map<String, Bank> = mapOf(
    "900" to Bank.SBER,
    "sberbank" to Bank.SBER,
    "tinkoff" to Bank.TBANK,
    "t-bank" to Bank.TBANK,
    "tbank" to Bank.TBANK,
    "alfa-bank" to Bank.ALFA,
    "alfabank" to Bank.ALFA,
    "vtb" to Bank.VTB,
    "vtb24" to Bank.VTB,
    "gazprombank" to Bank.GAZPROM,
    "raiffeisen" to Bank.RAIFFEISEN,
    "ozon" to Bank.OZON,
    "ozonbank" to Bank.OZON,
    "ozon bank" to Bank.OZON,
    "bcs" to Bank.BCS,
    "bcsbank" to Bank.BCS,
    "bcs bank" to Bank.BCS,
    "bcs-bank" to Bank.BCS,
    "yandexbank" to Bank.YANDEX,
    "sovcombank" to Bank.SOVCOM,
    "halva" to Bank.SOVCOM,
)

fun bankByPackage(pkg: String): Bank? = PACKAGES[pkg]

fun bankBySmsSender(sender: String): Bank? = SENDERS[sender.trim().lowercase()]
