package io.github.lumenridge.shiftcue.runtime

import android.app.Application
import android.content.res.Configuration
import io.github.lumenridge.shiftcue.R
import io.github.lumenridge.shiftcue.platform.ProbeKind
import io.github.lumenridge.shiftcue.platform.ProbeResult
import java.time.LocalDateTime
import java.util.Locale
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class LogLocalizationTest {
    private val contexts = listOf(Locale.ENGLISH, Locale.SIMPLIFIED_CHINESE, Locale.JAPANESE).map { locale ->
        RuntimeEnvironment.getApplication().createConfigurationContext(Configuration().apply { setLocale(locale) })
    }

    @Test fun eventCodesSurviveRoundTripAndRenderInCurrentLanguage() {
        val time = LocalDateTime.of(2026, 1, 5, 19, 3, 2)
        for (event in LogEvent.entries) {
            val recorded = RecordedLog(time, event)
            val decoded = RecordedLog.decode(recorded.encode())
            assertEquals(recorded, decoded)
            assertEquals(3, contexts.map { context ->
                decoded.resolve(context).also { line ->
                    assertTrue(line.contains("19:03:02"))
                    assertTrue(line.contains(context.getString(event.category.label)))
                    assertTrue(line.contains(context.getString(event.text)))
                }
            }.toSet().size)
        }
    }

    @Test fun oldAndUnknownLinesKeepTheirOriginalText() {
        for (line in listOf("01-05 09:01:00 异常 · 停用待补偿", "v1|future|unknown", "v1|bad|schedule/disabled")) {
            val decoded = RecordedLog.decode(line)
            contexts.forEach { assertEquals(line, decoded.resolve(it)) }
        }
    }

    @Test fun unsupportedLocaleUsesEnglishForBothDateAndMessage() {
        val fallback = RuntimeEnvironment.getApplication().createConfigurationContext(
            Configuration().apply { setLocale(Locale.FRANCE) },
        )
        val log = RecordedLog(LocalDateTime.of(2026, 1, 5, 19, 3), LogEvent.CHECKING_WINDOW)
        assertEquals(log.resolve(contexts.first()), log.resolve(fallback))
    }

    @Test fun timedOutProbeRetainsRejectionAndResolvesItInTheCurrentLanguage() {
        val rejection = ProbeResult.Error(R.string.logs_probe_mock, ProbeKind.MOCK, R.string.logs_provider_network)
        val timeout = rejection.withTimeout()
        assertEquals(ProbeKind.MOCK, timeout.kind)
        for (context in contexts) {
            val network = context.getString(R.string.logs_provider_network)
            val warning = context.getString(R.string.logs_probe_mock_warning, network)
            assertEquals(context.getString(R.string.logs_probe_timeout_reason, warning),
                timeout.resolve(context, diagnostic = true))
            assertEquals(context.getString(R.string.logs_probe_mock, network), rejection.resolve(context))
        }
    }
}
