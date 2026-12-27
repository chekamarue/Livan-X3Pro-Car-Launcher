package app.x3pro.service

import android.app.Activity
import android.content.Intent
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle

/**
 * Invisible activity that asks for screen-capture permission (needed for the
 * car's "Phone screen" tile) and hands the result to [UsbLinkForegroundService].
 */
class ProjectionRequestActivity : Activity() {
    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(app.x3pro.i18n.AppLanguage.wrap(newBase))
    }


    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // After process death during the consent dialog the system recreates
        // this activity with no result to deliver -- finish instead of sitting
        // invisible on the stack forever.
        if (savedInstanceState != null) { finish(); return }
        val mpm = getSystemService(MediaProjectionManager::class.java)
        val captureIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            mpm.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay())
        } else {
            mpm.createScreenCaptureIntent()
        }
        startActivityForResult(captureIntent, REQUEST_CODE)
    }

    @Deprecated("Activity result API not used in this plain Activity")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_CODE && resultCode == RESULT_OK && data != null) {
            startForegroundService(
                Intent(this, UsbLinkForegroundService::class.java)
                    .setAction(UsbLinkForegroundService.ACTION_PROJECTION_GRANTED)
                    .putExtra(UsbLinkForegroundService.EXTRA_RESULT_CODE, resultCode)
                    .putExtra(UsbLinkForegroundService.EXTRA_RESULT_DATA, data)
            )
        }
        finish()
    }

    companion object {
        private const val REQUEST_CODE = 41
    }
}
