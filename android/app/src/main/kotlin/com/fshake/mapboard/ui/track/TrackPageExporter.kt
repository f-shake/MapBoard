package com.fshake.mapboard.ui.track

import android.content.ContentValues
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.view.PixelCopy
import android.view.Window
import androidx.core.graphics.createBitmap
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import android.content.Context
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 把详情页整页抓成一张图，存进相册。
 *
 * 为什么要抓窗口而不是抓 Compose 的绘制层：页面里含一块**真的地图**（`AndroidView` 里的
 * Esri `MapView`），它不归 Compose 的绘制树管，`GraphicsLayer` 抓出来那一块是空的。
 * `PixelCopy` 抓的是窗口最终合成的画面，地图只要是用纹理合成的就一起进来了。
 *
 * 调用的时序很重要：必须在页面已经画过至少一帧之后抓，且抓的时候窗口在前台；失败就返回
 * null，由界面提示，不阻塞。
 */
@Singleton
class TrackPageExporter @Inject constructor(
    @ApplicationContext private val context: Context,
) {

    /**
     * 抓窗口里 [rect] 这一块（窗口坐标系）。
     *
     * 返回 null 表示这次没抓到（窗口正在消失、被别的窗口盖住、设备不支持等）：调用方应
     * 直接提示而不是重试——用户再点一次就够了。
     */
    suspend fun capture(window: Window, rect: Rect): Bitmap? {
        if (rect.width() <= 0 || rect.height() <= 0) {
            return null
        }
        return suspendCancellableCoroutine { continuation ->
            val bitmap = runCatching {
                createBitmap(rect.width(), rect.height(), Bitmap.Config.ARGB_8888)
            }.getOrNull()
            if (bitmap == null) {
                continuation.resume(null)
                return@suspendCancellableCoroutine
            }
            val handler = Handler(Looper.getMainLooper())
            runCatching {
                PixelCopy.request(
                    window,
                    rect,
                    bitmap,
                    { result ->
                        if (result == PixelCopy.SUCCESS) {
                            continuation.resume(bitmap)
                        } else {
                            Timber.w("整页截图失败：PixelCopy result=%d", result)
                            continuation.resume(null)
                        }
                    },
                    handler,
                )
            }.onFailure {
                Timber.w(it, "整页截图失败：无法发起 PixelCopy")
                continuation.resume(null)
            }
        }
    }

    /**
     * 把逐屏抓到的若干块拼成一张长图，四周留 [paddingPx] 的底色边距。
     *
     * 每块带自己的滚动偏移 [pieces]，直接按偏移贴上去——重叠部分自然覆盖，不需要另外算对齐；
     * 最后一块贴到底就是整页的高度。这样拼比“按重叠量逐块裁”简单，也不会因为一次滚动没滚到位
     * 就整张错位。
     *
     * [paddingPx] 是给整张图留的留白：抓图范围取的是正文内框，页面的页边距在容器身上，
     * 不留这一圈，导出的图就是文字顶到边缘的样子。
     */
    fun stitch(
        pieces: List<Pair<Int, Bitmap>>,
        width: Int,
        totalHeight: Int,
        paddingPx: Int = 0,
        backgroundColor: Int = android.graphics.Color.WHITE,
    ): Bitmap? {
        if (pieces.isEmpty()) {
            return null
        }
        val size = stitchedCanvasSize(width, totalHeight, paddingPx) ?: return null
        return runCatching {
            val output = createBitmap(size.width, size.height, Bitmap.Config.ARGB_8888)
            val canvas = android.graphics.Canvas(output)
            if (paddingPx > 0) {
                canvas.drawColor(backgroundColor)
            }
            pieces.forEach { (offset, bitmap) ->
                canvas.drawBitmap(bitmap, paddingPx.toFloat(), (offset + paddingPx).toFloat(), null)
            }
            output
        }.getOrElse {
            Timber.w(it, "拼接整页图片失败")
            null
        }
    }

    /**
     * 存进系统相册的 `Pictures/MapBoard`。
     *
     * 用 MediaStore 而不是直接写文件：Android 10 起应用无权往公共相册目录写裸文件，
     * MediaStore 会替我们登记并通知相册刷新（用户马上能在相册里看到）。
     */
    suspend fun saveToGallery(bitmap: Bitmap, name: String): Boolean = withContext(Dispatchers.IO) {
        // RELATIVE_PATH / IS_PENDING 是 API 29 才有的常量：minSdk 28 的设备上直接引用会
        // NoSuchFieldError。Android 9 走 legacy 相册路径还没实现（待裁决），先返回失败而不是崩。
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            Timber.w("Android 10 以下的相册导出尚未实现")
            return@withContext false
        }
        runCatching {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, "$name.png")
                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                put(
                    MediaStore.Images.Media.RELATIVE_PATH,
                    "${Environment.DIRECTORY_PICTURES}/MapBoard",
                )
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: return@runCatching false
            // 写失败要把刚插进去的那一行删掉，否则相册里留一条 IS_PENDING=1 的脏记录（永远不可见）
            val written = runCatching {
                resolver.openOutputStream(uri)?.use { stream ->
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)
                } ?: false
            }.getOrElse {
                Timber.w(it, "写入相册失败")
                false
            }
            if (!written) {
                runCatching { resolver.delete(uri, null, null) }
                return@runCatching false
            }
            values.clear()
            values.put(MediaStore.Images.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            true
        }.getOrElse {
            Timber.w(it, "保存整页截图失败")
            false
        }
    }
}
