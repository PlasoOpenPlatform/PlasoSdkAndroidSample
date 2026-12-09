package cn.plaso.liveclasssdkdemo.plaso

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import cn.plaso.liveclasssdkdemo.R

/** Plaso 通道资料中心：单页预解析列表（insertPreParsedDocument）。 */
class PlasoCloudFilePickerActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_plaso_cloud_file_picker)
        if (savedInstanceState == null) {
            supportFragmentManager.beginTransaction()
                .replace(R.id.plasoFileContainer, PlasoCloudFileListFragment())
                .commit()
        }
    }
}