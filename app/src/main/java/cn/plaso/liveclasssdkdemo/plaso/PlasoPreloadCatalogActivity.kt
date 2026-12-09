package cn.plaso.liveclasssdkdemo.plaso

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.Toolbar
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import cn.plaso.liveclasssdkdemo.R
import cn.plaso.liveclasssdkdemo.preload.PlasoFileRecord
import cn.plaso.liveclasssdkdemo.preload.PlasoPreparseClient
import cn.plaso.liveclasssdkdemo.preload.PreloadListSupport
import cn.plaso.liveclasssdkdemo.preload.PreloadPickItem
import java.util.concurrent.atomic.AtomicInteger

/** Demo 资料中心：上传仅存库，选择确定后绑定课堂并回填 JSON。 */
class PlasoPreloadCatalogActivity : AppCompatActivity() {

    private lateinit var hintView: TextView
    private lateinit var recyclerView: RecyclerView
    private lateinit var footer: View
    private lateinit var selectedCountView: TextView
    private lateinit var confirmButton: Button

    private val httpClient by lazy { PlasoPreparseClient.newHttpClient() }
    private val rows = mutableListOf<CatalogRow>()
    private val selectedIds = linkedSetOf<String>()
    private var selectionMode = false
    private var isUploading = false

    private val meetingId: String by lazy {
        intent.getStringExtra(EXTRA_MEETING_ID).orEmpty().trim()
    }

    private val adapter = CatalogAdapter()

    private val pickUpload =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
            if (uri != null) uploadFile(uri)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_plaso_preload_catalog)

        val toolbar = findViewById<Toolbar>(R.id.toolbarPlasoCatalog)
        setSupportActionBar(toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)

        hintView = findViewById(R.id.tvPlasoCatalogHint)
        recyclerView = findViewById(R.id.rvPlasoCatalog)
        footer = findViewById(R.id.plasoCatalogFooter)
        selectedCountView = findViewById(R.id.tvPlasoCatalogSelectedCount)
        confirmButton = findViewById(R.id.btnPlasoCatalogConfirm)

        recyclerView.layoutManager = LinearLayoutManager(this)
        recyclerView.adapter = adapter

        updateHint()
        confirmButton.setOnClickListener { onConfirmSelection() }
        reloadList()
    }

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.menu_plaso_preload_catalog, menu)
        return true
    }

    override fun onPrepareOptionsMenu(menu: Menu): Boolean {
        menu.findItem(R.id.action_plaso_select)?.title = if (selectionMode) {
            getString(R.string.preload_catalog_cancel_select)
        } else {
            getString(R.string.preload_catalog_start_select)
        }
        menu.findItem(R.id.action_plaso_upload)?.isEnabled = !isUploading
        return super.onPrepareOptionsMenu(menu)
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        return when (item.itemId) {
            R.id.action_plaso_refresh -> {
                reloadList()
                true
            }
            R.id.action_plaso_upload -> {
                pickUpload.launch(UPLOAD_MIME_TYPES)
                true
            }
            R.id.action_plaso_select -> {
                toggleSelectionMode()
                true
            }
            else -> super.onOptionsItemSelected(item)
        }
    }

    private fun updateHint() {
        hintView.text = if (meetingId.isEmpty()) {
            getString(R.string.preload_catalog_hint_no_meeting)
        } else {
            getString(R.string.preload_catalog_hint_with_meeting, meetingId)
        }
    }

    private fun toggleSelectionMode() {
        selectionMode = !selectionMode
        if (!selectionMode) selectedIds.clear()
        updateFooter()
        adapter.notifyDataSetChanged()
        invalidateOptionsMenu()
    }

    private fun updateFooter() {
        footer.visibility = if (selectionMode) View.VISIBLE else View.GONE
        selectedCountView.text = getString(R.string.preload_catalog_selected_count_fmt, selectedIds.size)
        confirmButton.isEnabled = selectedIds.isNotEmpty()
        val bottom = if (selectionMode) resources.getDimensionPixelSize(R.dimen.plaso_catalog_footer_height) else 0
        recyclerView.setPadding(0, 0, 0, bottom)
    }

    private fun reloadList() {
        PlasoPreparseClient.fetchPlasoFileList(
            httpClient,
            onSuccess = { records ->
                if (isFinishing) return@fetchPlasoFileList
                // 在回调线程构建新列表，主线程一次性替换，避免与 RecyclerView 布局并发读写 rows
                val newRows = records.map { record ->
                    val pick = PlasoPreparseClient.toPreloadPickItem(record)
                    CatalogRow(record, pick, pick != null)
                }
                runOnUiThread {
                    if (isFinishing) return@runOnUiThread
                    rows.clear()
                    rows.addAll(newRows)
                    // 刷新后只保留仍然存在且可选的条目，避免已选数量与实际不一致
                    val selectableIds = rows.filter { it.selectable }.map { it.record.id }.toSet()
                    selectedIds.retainAll(selectableIds)
                    updateFooter()
                    adapter.notifyDataSetChanged()
                }
            },
            onFailure = {
                runOnUiThread {
                    rows.clear()
                    selectedIds.clear()
                    updateFooter()
                    adapter.notifyDataSetChanged()
                    Toast.makeText(
                        this,
                        getString(R.string.preload_pick_failed, it.message ?: "unknown"),
                        Toast.LENGTH_LONG,
                    ).show()
                }
            },
        )
    }

    private fun uploadFile(uri: Uri) {
        val displayName = queryDisplayName(uri) ?: "upload.bin"
        val ext = displayName.substringAfterLast('.', "").lowercase()
        if (ext !in ALLOWED_UPLOAD_EXT) {
            Toast.makeText(this, R.string.preload_upload_type_rejected, Toast.LENGTH_LONG).show()
            return
        }
        isUploading = true
        invalidateOptionsMenu()
        val loading = Toast.makeText(this, R.string.preload_uploading, Toast.LENGTH_SHORT)
        loading.show()
        PlasoPreparseClient.uploadPlasoFile(
            httpClient,
            this,
            uri,
            displayName,
            onSuccess = {
                runOnUiThread {
                    loading.cancel()
                    isUploading = false
                    invalidateOptionsMenu()
                    Toast.makeText(this, R.string.preload_upload_success, Toast.LENGTH_SHORT).show()
                    reloadList()
                }
            },
            onFailure = { err ->
                runOnUiThread {
                    loading.cancel()
                    isUploading = false
                    invalidateOptionsMenu()
                    Toast.makeText(
                        this,
                        getString(R.string.preload_upload_failed, err.message ?: "unknown"),
                        Toast.LENGTH_LONG,
                    ).show()
                }
            },
        )
    }

    private fun onConfirmSelection() {
        val picked = rows.filter { selectedIds.contains(it.record.id) && it.pickItem != null }
        val items = picked.mapNotNull { it.pickItem }
        if (items.isEmpty()) {
            Toast.makeText(this, R.string.preload_pick_empty, Toast.LENGTH_SHORT).show()
            return
        }
        val json = PreloadListSupport.formatListForEditor(
            PreloadListSupport.buildEntriesFromPickItems(items),
        )
        val fileIds = picked.map { it.record.id }.filter { it.isNotBlank() }
        if (meetingId.isEmpty() || fileIds.isEmpty()) {
            finishWithJson(json)
            return
        }
        confirmButton.isEnabled = false
        // 回调在 OkHttp 线程池并发执行，计数必须是原子的，否则可能丢更新导致永远到不了 0
        val failures = AtomicInteger(0)
        val pending = AtomicInteger(fileIds.size)
        fileIds.forEach { fileId ->
            PlasoPreparseClient.bindMeetingFile(
                httpClient,
                meetingId,
                fileId,
                onSuccess = {
                    if (pending.decrementAndGet() == 0) {
                        onBindDone(json, failures.get(), fileIds.size)
                    }
                },
                onFailure = {
                    failures.incrementAndGet()
                    if (pending.decrementAndGet() == 0) {
                        onBindDone(json, failures.get(), fileIds.size)
                    }
                },
            )
        }
    }

    private fun onBindDone(json: String, failures: Int, total: Int) {
        runOnUiThread {
            confirmButton.isEnabled = true
            if (failures > 0) {
                AlertDialog.Builder(this)
                    .setTitle(R.string.preload_bind_partial_title)
                    .setMessage(getString(R.string.preload_bind_partial_message, failures, total))
                    .setPositiveButton(android.R.string.ok) { _, _ -> finishWithJson(json) }
                    .show()
            } else {
                finishWithJson(json)
            }
        }
    }

    private fun finishWithJson(json: String) {
        setResult(RESULT_OK, Intent().putExtra(RESULT_PRELOAD_JSON, json))
        finish()
    }

    private fun queryDisplayName(uri: Uri): String? {
        contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (cursor.moveToFirst() && nameIndex >= 0) {
                return cursor.getString(nameIndex)
            }
        }
        return null
    }

    private data class CatalogRow(
        val record: PlasoFileRecord,
        val pickItem: PreloadPickItem?,
        val selectable: Boolean,
    )

    private inner class CatalogAdapter : RecyclerView.Adapter<CatalogAdapter.Holder>() {

        inner class Holder(itemView: View) : RecyclerView.ViewHolder(itemView) {
            val checkBox: CheckBox = itemView.findViewById(R.id.cbPlasoCatalogSelect)
            val title: TextView = itemView.findViewById(R.id.tvPlasoCatalogTitle)
            val detail: TextView = itemView.findViewById(R.id.tvPlasoCatalogDetail)
        }

        override fun onCreateViewHolder(parent: android.view.ViewGroup, viewType: Int): Holder {
            val view = layoutInflater.inflate(R.layout.layout_plaso_catalog_item, parent, false)
            return Holder(view)
        }

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val row = rows[position]
            holder.title.text = row.record.title
            val parts = mutableListOf(row.record.status)
            if (row.record.convertPages > 0) parts.add("${row.record.convertPages} 页")
            if (row.record.id.isNotBlank()) parts.add("id: ${row.record.id}")
            if (row.record.targetPath.isNotBlank()) parts.add(row.record.targetPath)
            holder.detail.text = parts.joinToString(" · ")

            val showSelect = selectionMode && row.selectable
            holder.checkBox.visibility = if (showSelect) View.VISIBLE else View.GONE
            holder.checkBox.isChecked = selectedIds.contains(row.record.id)
            holder.itemView.isEnabled = !selectionMode || row.selectable
            holder.itemView.alpha = if (!selectionMode || row.selectable) 1f else 0.5f

            holder.itemView.setOnClickListener {
                // 用最新的绑定位置取行，避免列表刷新后 position 过期
                val pos = holder.bindingAdapterPosition
                if (pos == RecyclerView.NO_POSITION) return@setOnClickListener
                val current = rows.getOrNull(pos) ?: return@setOnClickListener
                if (!selectionMode || !current.selectable) return@setOnClickListener
                val id = current.record.id
                if (selectedIds.contains(id)) selectedIds.remove(id) else selectedIds.add(id)
                notifyItemChanged(pos)
                updateFooter()
            }
        }

        override fun getItemCount(): Int = rows.size
    }

    companion object {
        const val EXTRA_MEETING_ID = "meeting_id"
        const val RESULT_PRELOAD_JSON = "preload_json"

        private val ALLOWED_UPLOAD_EXT = setOf(
            "pdf", "ppt", "pptx", "doc", "docx", "xls", "xlsx",
        )
        private val UPLOAD_MIME_TYPES = arrayOf(
            "application/pdf",
            "application/vnd.ms-powerpoint",
            "application/vnd.openxmlformats-officedocument.presentationml.presentation",
            "application/msword",
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
            "application/vnd.ms-excel",
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
        )

        fun intent(context: Context, meetingId: String): Intent {
            return Intent(context, PlasoPreloadCatalogActivity::class.java).apply {
                putExtra(EXTRA_MEETING_ID, meetingId)
            }
        }
    }
}