package tm.veloxpass.core.designsystem

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

object CyberIcons {
    private val Ink = SolidColor(Color.Black)

    private inline fun cyberIcon(
        name: String,
        block: ImageVector.Builder.() -> Unit,
    ): ImageVector = ImageVector.Builder(
        name = name,
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply(block).build()

    private inline fun ImageVector.Builder.cyberStroke(
        width: Float = 1.75f,
        alpha: Float = 1f,
        fillAlpha: Float = 0f,
        cap: StrokeCap = StrokeCap.Square,
        join: StrokeJoin = StrokeJoin.Miter,
        crossinline builder: PathBuilder.() -> Unit,
    ) {
        path(
            fill = if (fillAlpha > 0f) Ink else null,
            fillAlpha = fillAlpha,
            stroke = Ink,
            strokeAlpha = alpha,
            strokeLineWidth = width,
            strokeLineCap = cap,
            strokeLineJoin = join,
        ) { builder() }
    }

    val Schedule: ImageVector by lazy {
        cyberIcon("CyberSchedule") {
            cyberStroke(fillAlpha = 0.10f) {
                moveTo(12f, 2.8f); lineTo(18.5f, 5.5f); lineTo(21.2f, 12f)
                lineTo(18.5f, 18.5f); lineTo(12f, 21.2f); lineTo(5.5f, 18.5f)
                lineTo(2.8f, 12f); lineTo(5.5f, 5.5f); close()
            }
            cyberStroke(width = 1.8f) {
                moveTo(12f, 7f); lineTo(12f, 12f); lineTo(16f, 14.2f)
            }
        }
    }

    val Tasks: ImageVector by lazy {
        cyberIcon("CyberTasks") {
            cyberStroke(alpha = 0.65f, width = 1.6f) {
                moveTo(12f, 2.5f); lineTo(12f, 5.5f)
                moveTo(12f, 18.5f); lineTo(12f, 21.5f)
                moveTo(2.5f, 12f); lineTo(5.5f, 12f)
                moveTo(18.5f, 12f); lineTo(21.5f, 12f)
            }
            cyberStroke(fillAlpha = 0.08f) {
                moveTo(12f, 4.5f); lineTo(17.5f, 6.5f); lineTo(19.5f, 12f)
                lineTo(17.5f, 17.5f); lineTo(12f, 19.5f); lineTo(6.5f, 17.5f)
                lineTo(4.5f, 12f); lineTo(6.5f, 6.5f); close()
            }
            cyberStroke(width = 1.9f) {
                moveTo(9f, 12.2f); lineTo(11.1f, 14.3f); lineTo(15.3f, 9.7f)
            }
        }
    }

    val Tickets: ImageVector by lazy {
        cyberIcon("CyberTickets") {
            cyberStroke(fillAlpha = 0.10f) {
                moveTo(3f, 6.5f); lineTo(21f, 6.5f); lineTo(21f, 10.2f)
                lineTo(19.2f, 12f); lineTo(21f, 13.8f); lineTo(21f, 17.5f)
                lineTo(3f, 17.5f); lineTo(3f, 13.8f); lineTo(4.8f, 12f)
                lineTo(3f, 10.2f); close()
            }
            cyberStroke(width = 1.5f, alpha = 0.6f) {
                moveTo(14.5f, 8.2f); lineTo(14.5f, 10.2f)
                moveTo(14.5f, 11.4f); lineTo(14.5f, 13.0f)
                moveTo(14.5f, 14.2f); lineTo(14.5f, 16.0f)
            }
        }
    }

    val VaultMask: ImageVector by lazy {
        cyberIcon("CyberVault") {
            cyberStroke(fillAlpha = 0.10f) {
                moveTo(12f, 2.8f); lineTo(19.5f, 6f); lineTo(19.5f, 12.4f)
                lineTo(16.2f, 18.2f); lineTo(12f, 21.2f); lineTo(7.8f, 18.2f)
                lineTo(4.5f, 12.4f); lineTo(4.5f, 6f); close()
            }
            cyberStroke(width = 1.6f) {
                moveTo(12f, 9f); lineTo(14.6f, 11.6f); lineTo(12f, 14.2f)
                lineTo(9.4f, 11.6f); close()
            }
        }
    }

    val Rail: ImageVector by lazy {
        cyberIcon("CyberRail") {
            cyberStroke(fillAlpha = 0.12f) {
                moveTo(6f, 4f); lineTo(18f, 4f); lineTo(19.5f, 6f)
                lineTo(19.5f, 16.5f); lineTo(17.5f, 18.5f); lineTo(6.5f, 18.5f)
                lineTo(4.5f, 16.5f); lineTo(4.5f, 6f); close()
            }
            cyberStroke(width = 1.6f) {
                moveTo(7f, 7.5f); lineTo(17f, 7.5f); lineTo(17f, 12f); lineTo(7f, 12f); close()
                moveTo(8f, 18.5f); lineTo(6f, 21.5f)
                moveTo(16f, 18.5f); lineTo(18f, 21.5f)
            }
        }
    }

    val Air: ImageVector by lazy {
        cyberIcon("CyberAir") {
            cyberStroke(fillAlpha = 0.12f) {
                moveTo(12f, 2.5f)
                lineTo(14f, 9f)
                lineTo(21f, 13.5f)
                lineTo(21f, 15.8f)
                lineTo(14f, 13.5f)
                lineTo(14f, 18.2f)
                lineTo(17f, 20.4f)
                lineTo(17f, 21.8f)
                lineTo(12f, 20.4f)
                lineTo(7f, 21.8f)
                lineTo(7f, 20.4f)
                lineTo(10f, 18.2f)
                lineTo(10f, 13.5f)
                lineTo(3f, 15.8f)
                lineTo(3f, 13.5f)
                lineTo(10f, 9f)
                close()
            }
        }
    }

    val Swap: ImageVector by lazy {
        cyberIcon("CyberSwap") {
            cyberStroke {
                moveTo(4f, 8f); lineTo(19f, 8f)
                moveTo(15.5f, 4.5f); lineTo(19.5f, 8f); lineTo(15.5f, 11.5f)
                moveTo(20f, 16f); lineTo(5f, 16f)
                moveTo(8.5f, 12.5f); lineTo(4.5f, 16f); lineTo(8.5f, 19.5f)
            }
        }
    }

    val Bolt: ImageVector by lazy {
        cyberIcon("CyberBolt") {
            cyberStroke(fillAlpha = 0.15f) {
                moveTo(13.5f, 2.5f); lineTo(5.5f, 13.5f); lineTo(11.5f, 13.5f)
                lineTo(10.5f, 21.5f); lineTo(18.5f, 10.5f); lineTo(12.5f, 10.5f); close()
            }
        }
    }

    val Stop: ImageVector by lazy {
        cyberIcon("CyberStop") {
            cyberStroke(fillAlpha = 0.16f) {
                moveTo(8f, 3.5f); lineTo(16f, 3.5f); lineTo(20.5f, 8f); lineTo(20.5f, 16f)
                lineTo(16f, 20.5f); lineTo(8f, 20.5f); lineTo(3.5f, 16f); lineTo(3.5f, 8f); close()
            }
            cyberStroke(fillAlpha = 0.4f) {
                moveTo(9f, 9f); lineTo(15f, 9f); lineTo(15f, 15f); lineTo(9f, 15f); close()
            }
        }
    }

    val PulseWave: ImageVector by lazy {
        cyberIcon("CyberPulseWave") {
            cyberStroke(width = 1.9f) {
                moveTo(2.5f, 12f); lineTo(6.5f, 12f); lineTo(9f, 6f)
                lineTo(12.5f, 18f); lineTo(15.5f, 9f); lineTo(17.5f, 12f); lineTo(21.5f, 12f)
            }
        }
    }
}
