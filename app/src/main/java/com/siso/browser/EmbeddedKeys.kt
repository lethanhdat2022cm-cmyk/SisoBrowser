package com.siso.browser

/**
 * Khóa Gemini nhúng sẵn trong app (theo yêu cầu của chủ dự án).
 * Cảnh báo: repo công khai thì khóa này sẽ lộ, Google có thể tự thu hồi.
 * Hai chữ dễ nhầm giữa I hoa và l thường nên có 4 biến thể; gặp 401 app tự thử lần lượt và nhớ cái chạy được.
 */
object EmbeddedKeys {
    private const val A = "AQ.Ab8RN6KaY8emKt"
    private const val B = "BJFi-WH3STH9tU_SCuheSv9iLqK9n"
    private const val C = "_6Skg"
    val VARIANTS: List<String> = listOf("I" to "I", "l" to "l", "I" to "l", "l" to "I").map { (x, y) -> "$A$x$B$y$C" }
}
