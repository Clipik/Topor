package app.topor.core.bank

import app.topor.core.domain.Currency
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

/** The sample texts are stand-ins until real messages from the banks are collected; each real one becomes its own test. */
class BankParseTest {
    private val t = LocalDateTime.of(2026, 11, 16, 14, 2)
    private fun spend(bank: Bank, text: String) = (parseBankMessage(bank, text, t) as BankParse.Spend).spend

    @Test fun sberSms() {
        val s = spend(Bank.SBER, "VISA1234 14:02 Покупка 1 250р PYATEROCHKA 6123 Баланс: 10 000р")
        assertEquals(1250.0, s.amount, 0.001)
        assertEquals(Currency.RUB, s.currency)
        assertEquals("PYATEROCHKA 6123", s.merchant)
        assertEquals("1234", s.card)
        assertEquals(t, s.time)
        assertEquals(Bank.SBER, s.bank)
        assertFalse(s.transfer)
    }

    @Test fun tbankPush() {
        val s = spend(Bank.TBANK, "Покупка, карта *1234. 1 250,50 RUB. PYATEROCHKA. Доступно 10 000 RUB")
        assertEquals(1250.5, s.amount, 0.001)
        assertEquals("PYATEROCHKA", s.merchant)
        assertEquals("1234", s.card)
    }

    @Test fun transferIsMarked() {
        assertTrue(spend(Bank.SBER, "Перевод 500р Иван И. Баланс: 9 500р").transfer)
    }

    @Test fun amountFormats() {
        assertEquals(1250.5, parseRubAmount("1 250,50")!!, 0.001)
        assertEquals(1250.5, parseRubAmount("1 250.50")!!, 0.001)
        assertEquals(1250.0, parseRubAmount("1250")!!, 0.001)
        val alfa = spend(Bank.ALFA, "Оплата 1 250 ₽ в KOFEMANIA, карта *5678")
        assertEquals(1250.0, alfa.amount, 0.001)
        assertEquals("KOFEMANIA", alfa.merchant)
        assertEquals("5678", alfa.card)
        assertEquals(990.0, spend(Bank.VTB, "Списание 990 руб. MAGNIT").amount, 0.001)
    }

    @Test fun usdPurchaseKeepsCurrency() {
        val s = spend(Bank.TBANK, "Покупка, карта *1234. 12,99 USD. NETFLIX.COM")
        assertEquals(Currency.USD, s.currency)
        assertEquals(12.99, s.amount, 0.001)
    }

    @Test fun phoneTopUpPaidByCardIsASpend() {
        assertEquals(300.0, spend(Bank.SBER, "Оплата 300р МТС пополнение телефона").amount, 0.001)
    }

    @Test fun notSpends() {
        listOf(
            "Поступление 5 000р от Иван И. Баланс: 15 000р",
            "Зачисление зарплаты 50 000 ₽",
            "Возврат 1 250р PYATEROCHKA",
            "Отмена покупки 1 250 RUB",
            "Отказ: недостаточно средств. Покупка 1 250р",
            "Код для подтверждения покупки 1 250р: 123456. Никому не сообщайте",
            "Кешбэк до 30% на кафе — подключите сегодня",
            "Перевод от Иван И. 5 000р",
            "Перевод +5 000р от Иван И.",
        ).forEach { assertEquals(it, BankParse.NotSpend, parseBankMessage(Bank.SBER, it, t)) }
    }

    @Test fun digitsBeforeTheAmountAreNotGluedOn() {
        assertEquals(500.0, spend(Bank.SBER, "Покупка 16.11 500р PYATEROCHKA").amount, 0.001)
        assertEquals(500.0, spend(Bank.SBER, "Оплата 14:05 500р MAGNIT").amount, 0.001)
        assertEquals(500.0, spend(Bank.SBER, "Оплата по карте *1234 500 р OZON").amount, 0.001)
    }

    @Test fun thinSpaceCapitalRoubleAndRur() {
        assertEquals(1250.0, spend(Bank.TBANK, "Покупка 1 250 RUB PYATEROCHKA").amount, 0.001)
        assertEquals(500.0, spend(Bank.SBER, "Покупка 500 Р MAGNIT").amount, 0.001)
        assertEquals(500.0, spend(Bank.SBER, "Покупка 500 РУБ MAGNIT").amount, 0.001)
        val rur = spend(Bank.ALFA, "Покупка 500 RUR MAGNIT")
        assertEquals(Currency.RUB, rur.currency)
        assertEquals(500.0, rur.amount, 0.001)
    }

    @Test fun cancelledDeclinedCodesAndIncomeAnywhereAreNotSpends() {
        listOf(
            "Покупка 500р PYATEROCHKA отменена",
            "Покупка 1 250р PYATEROCHKA отклонена: недостаточно средств",
            "Оплата 500р OZON. Отмена операции",
            "Подтвердите оплату 1 250р в OZON. Код: 123456",
            "Входящий перевод 5 000р от Иван И.",
            "Вам перевод 5 000 ₽ от Ивана И.",
            "Перевод 5 000р от Иван И.",
            "Перевод с карты 500р на вклад",
            "Перевод между своими счетами 500р",
        ).forEach { assertEquals(it, BankParse.NotSpend, parseBankMessage(Bank.SBER, it, t)) }
    }

    @Test fun shopPushesFromTheOzonAppAreNotSpends() {
        listOf(
            "Оплатите заказ 1 500 ₽ до 18:00, иначе он отменится",
            "Ваш заказ на 2 300 ₽ оплачен и передан в доставку",
            "Скидка 30% на всё — оплата 500 ₽ картой Ozon",
            "Промокод на 300 ₽ к покупке от 1 500 ₽",
        ).forEach { assertEquals(it, BankParse.NotSpend, parseBankMessage(Bank.OZON, it, t)) }
        assertEquals(500.0, spend(Bank.OZON, "Покупка 500 ₽ OZON.RU, карта *1234").amount, 0.001)
    }

    @Test fun shopNameWithCodeInsideIsStillASpend() {
        assertEquals("КОДЕКС", spend(Bank.SBER, "Покупка 500р КОДЕКС").merchant)
    }

    @Test fun spendWordWithoutAmountIsUnknown() {
        assertEquals(BankParse.Unknown, parseBankMessage(Bank.VTB, "Списание по счёту ****1234 на сумму сто рублей", t))
    }

    @Test fun eurIsUnknown() {
        assertEquals(BankParse.Unknown, parseBankMessage(Bank.TBANK, "Покупка, карта *1234. 10 EUR. LOUVRE", t))
    }

    @Test fun packagesAndSenders() {
        assertEquals(Bank.SBER, bankByPackage("ru.sberbankmobile"))
        assertEquals(Bank.TBANK, bankByPackage("com.idamob.tinkoff.android"))
        assertNull(bankByPackage("com.whatsapp"))
        assertEquals(Bank.SBER, bankBySmsSender("900"))
        assertEquals(Bank.TBANK, bankBySmsSender("T-Bank"))
        assertEquals(Bank.ALFA, bankBySmsSender("Alfa-Bank"))
        assertNull(bankBySmsSender("+79001234567"))
        assertEquals(Bank.OZON, bankByPackage("ru.ozon.fintech.finance"))
        assertEquals(Bank.OZON, bankByPackage("ru.ozon.app.android"))
        assertEquals(Bank.BCS, bankByPackage("ru.bcs.bcsbank"))
        assertEquals(Bank.OZON, bankBySmsSender("Ozon"))
        assertEquals(Bank.OZON, bankBySmsSender("OzonBank"))
        assertEquals(Bank.BCS, bankBySmsSender("BCS Bank"))
        assertEquals(Bank.BCS, bankBySmsSender("BCS"))
    }
}
