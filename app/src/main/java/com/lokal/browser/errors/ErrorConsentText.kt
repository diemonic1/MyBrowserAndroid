package com.lokal.browser.errors

/** Texts of the consent (PC ErrorConsent.cs). Adding a field to a report — check it against [WHAT]. */
object ErrorConsentText {
    const val WHAT = "Отправляются тип и место ошибки в программе, текст ошибки и версии MyBrowser, Android и WebView. " +
        "Адреса сайтов, пути к файлам, имена и почта из текста убираются, а о профилях с паролем не отправляется ничего. " +
        "Отчёты принимает сервис BugSnag."
    const val TITLE = "Помогите сделать MyBrowser надёжнее"
    const val QUESTION = "Если в программе случится ошибка, она может сама сообщить о ней разработчикам.\n\n$WHAT" +
        "\n\nИзменить решение можно в любой момент: меню → Настройки."
    const val AGREE = "Согласиться отправлять анонимные отчёты"
    const val REFUSE = "Отказаться"
    const val SURE_TITLE = "Действительно отказаться?"
    const val SURE = "Без отчётов разработчики не узнают об ошибках, которые случаются у вас, и вряд ли смогут помочь с ними."
    const val BACK = "Вернуться"
    const val REFUSE_ANYWAY = "Всё равно отказаться"
}
