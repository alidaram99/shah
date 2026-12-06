package io.miro.shah.core.coach.llm

import io.miro.shah.core.coach.config.CoachLanguage

/**
 * Error classes the UI can act on (SCREENS C1 error bubbles and S2 "Test connection" rows). [detail] is the
 * provider's own message for the "Details" sheet; it never contains the key (keys are sent only in headers and
 * we never echo request headers).
 */
sealed class LlmError(val status: Int?, val detail: String?) {
    class InvalidKey(status: Int?, detail: String?) : LlmError(status, detail)
    class ModelNotFound(status: Int?, detail: String?) : LlmError(status, detail)
    /** Billing exhausted / spend cap — retrying will not help. */
    class Quota(status: Int?, detail: String?) : LlmError(status, detail)
    /** Too many requests / overloaded for a moment — retry later. */
    class RateLimited(status: Int?, detail: String?, val retryAfterSeconds: Long? = null) : LlmError(status, detail)
    class NoNetwork(detail: String?) : LlmError(null, detail)
    class Timeout(detail: String?) : LlmError(null, detail)
    class Server(status: Int?, detail: String?) : LlmError(status, detail)
    class ContextTooLong(status: Int?, detail: String?) : LlmError(status, detail)
    /** The provider's safety system declined the request (Anthropic `stop_reason: refusal`). */
    class Refused(detail: String?) : LlmError(null, detail)
    /** The answer was cut by the output cap before a usable reply. */
    class Truncated(detail: String?) : LlmError(null, detail)
    class BadRequest(status: Int?, detail: String?) : LlmError(status, detail)
    class Unknown(status: Int?, detail: String?) : LlmError(status, detail)

    val kind: String get() = this::class.simpleName.orEmpty()

    /** Retrying the same request later may succeed. */
    val retryable: Boolean get() = this is RateLimited || this is NoNetwork || this is Timeout || this is Server

    override fun toString() = "$kind(status=$status, detail=$detail)"
}

class LlmException(val error: LlmError, cause: Throwable? = null) : Exception(error.toString(), cause)

/** User-facing wording (SCREENS §6 errors and §8 S2 test results), Arabic and English. */
object LlmErrorText {
    fun chat(error: LlmError, lang: CoachLanguage): String = pick(lang, when (error) {
        is LlmError.InvalidKey -> "رُفض مفتاح AI. تحقّق منه في الإعدادات." to "Your AI key was rejected. Check it in Settings."
        is LlmError.Quota, is LlmError.RateLimited ->
            "المزوّد مشغول أو وصلت للحد. حاول بعد دقيقة." to "The provider is busy or your limit was reached. Try again in a minute."
        is LlmError.NoNetwork -> "لا يوجد إنترنت. المدرّب الأساسي ما زال يساعدك." to "No internet. The basic coach can still help."
        is LlmError.Server, is LlmError.Timeout -> "المزوّد يواجه مشكلة الآن." to "The provider is having trouble right now."
        is LlmError.ContextTooLong ->
            "المحادثة طويلة. ابدأ محادثة جديدة لإجابات أدق." to "This chat is long. Start a new chat for sharper answers."
        is LlmError.ModelNotFound ->
            "هذا النموذج غير متاح لحسابك. اختر نموذجاً آخر." to "This model isn't available on your account. Pick another."
        is LlmError.Refused -> "لا أستطيع المساعدة في هذا الطلب. جرّب سؤالاً آخر عن الشطرنج." to
            "I can't help with that request. Try another chess question."
        is LlmError.Truncated -> "انقطعت الإجابة قبل أن تكتمل. جرّب «طول الإجابة: طويلة»." to
            "The answer was cut off. Try Answer length: Long."
        is LlmError.BadRequest, is LlmError.Unknown -> "حدث خطأ غير متوقع." to "Something unexpected happened."
    })

    /** The S2 "Test connection" result row. */
    fun test(error: LlmError, lang: CoachLanguage): String = pick(lang, when (error) {
        is LlmError.InvalidKey -> "المفتاح غير صحيح أو منتهي." to "The key is wrong or expired."
        is LlmError.ModelNotFound ->
            "هذا النموذج غير متاح لحسابك. اختر نموذجاً آخر." to "This model isn't available on your account. Pick another."
        is LlmError.Quota, is LlmError.RateLimited -> "وصلت للحد أو المزوّد مشغول. حاول لاحقاً." to "Limit reached or provider busy. Try later."
        is LlmError.NoNetwork -> "لا يوجد اتصال بالإنترنت." to "No internet connection."
        else -> "حدث خطأ غير متوقع." to "Something unexpected happened."
    })

    fun connected(millis: Long, lang: CoachLanguage): String {
        val s = String.format(java.util.Locale.ROOT, "%.1f", millis / 1000.0)
        return pick(lang, "متصل · ردّ خلال $s ث" to "Connected · replied in $s s")
    }

    private fun pick(lang: CoachLanguage, p: Pair<String, String>) = if (lang == CoachLanguage.AR) p.first else p.second
}
