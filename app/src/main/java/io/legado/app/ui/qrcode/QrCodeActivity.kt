package io.legado.app.ui.qrcode

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Bundle
import android.view.Menu
import android.view.MenuItem
import androidx.lifecycle.lifecycleScope
import com.google.zxing.Result
import io.legado.app.R
import io.legado.app.base.BaseActivity
import io.legado.app.databinding.ActivityQrcodeCaptureBinding
import io.legado.app.ui.file.HandleFileContract
import io.legado.app.utils.QRCodeUtils
import io.legado.app.utils.applyNavigationBarPadding
import io.legado.app.utils.readBytes
import io.legado.app.utils.toastOnUi
import io.legado.app.utils.viewbindingdelegate.viewBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class QrCodeActivity : BaseActivity<ActivityQrcodeCaptureBinding>(), ScanResultCallback {

    override val binding by viewBinding(ActivityQrcodeCaptureBinding::inflate)

    private val selectQrImage = registerForActivityResult(HandleFileContract()) { result ->
        val uri = result.uri ?: return@registerForActivityResult
        lifecycleScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    val bytes = uri.readBytes(applicationContext)
                    val bitmap = decodeSampledBitmap(bytes, 2048)
                    try {
                        bitmap?.let { QRCodeUtils.parseCodeResult(it) }
                    } finally {
                        bitmap?.recycle()
                    }
                }
            }.onSuccess { qrResult ->
                if (!isFinishing && !isDestroyed) {
                    onScanResultCallback(qrResult)
                }
            }.onFailure { error ->
                if (!isFinishing && !isDestroyed) {
                    toastOnUi(error.localizedMessage ?: "ERROR")
                }
            }
        }
    }

    private fun decodeSampledBitmap(bytes: ByteArray, maxDim: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var inSampleSize = 1
        while (bounds.outWidth / inSampleSize > maxDim || bounds.outHeight / inSampleSize > maxDim) {
            inSampleSize *= 2
        }
        val opts = BitmapFactory.Options().apply { this.inSampleSize = inSampleSize }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
    }

    override fun onActivityCreated(savedInstanceState: Bundle?) {
        binding.root.applyNavigationBarPadding(withInitialPadding = true)
        val fTag = "qrCodeFragment"
        if (supportFragmentManager.findFragmentByTag(fTag) == null) {
            val qrCodeFragment = QrCodeFragment()
            supportFragmentManager.beginTransaction()
                .replace(R.id.fl_content, qrCodeFragment, fTag)
                .commit()
        }
    }

    override fun onCompatCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.qr_code_scan, menu)
        return super.onCompatCreateOptionsMenu(menu)
    }

    override fun onCompatOptionsItemSelected(item: MenuItem): Boolean {
        when (item.itemId) {
            R.id.action_choose_from_gallery -> selectQrImage.launch {
                mode = HandleFileContract.IMAGE
            }
        }
        return super.onCompatOptionsItemSelected(item)
    }

    override fun onScanResultCallback(result: Result?) {
        val intent = Intent()
        intent.putExtra("result", result?.text)
        setResult(RESULT_OK, intent)
        finish()
    }

}