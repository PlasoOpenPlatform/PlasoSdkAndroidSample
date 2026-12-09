package cn.plaso.liveclasssdkdemo.plaso

import android.os.Bundle
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import cn.plaso.liveclasssdkdemo.DemoApp
import cn.plaso.liveclasssdkdemo.R
import cn.plaso.liveclasssdkdemo.preload.PlasoPreparseClient
import cn.plaso.liveclasssdkdemo.resourcecenter.FileItem
import cn.plaso.liveclasssdkdemo.resourcecenter.FileListAdapter
import cn.plaso.upime.UpimeObject
import okhttp3.OkHttpClient

/**
 * 第三种接入：api/plaso 列表 + insertPreParsedDocument。
 * 仅在不走默认资料中心时使用。
 */
class PlasoCloudFileListFragment : Fragment() {
    private lateinit var recyclerView: RecyclerView
    private val adapter = FileListAdapter()
    private val okHttpClient by lazy { OkHttpClient.Builder().build() }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View? = inflater.inflate(R.layout.fragment_cloud_file_list, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        recyclerView = view.findViewById(R.id.fileListView)
        recyclerView.layoutManager = LinearLayoutManager(requireContext())
        recyclerView.setHasFixedSize(true)
        recyclerView.adapter = adapter
        adapter.onItemClick = { item -> handleItemClick(item) }
    }

    override fun onResume() {
        super.onResume()
        fetchPlasoList()
    }

    private fun fetchPlasoList() {
        PlasoPreparseClient.fetchPlasoFileList(
            okHttpClient,
            onSuccess = { records ->
                val list = records
                    .filter { it.status.equals("completed", ignoreCase = true) }
                    .map { record ->
                        FileItem(
                            title = record.title,
                            url = record.url,
                            totalPages = record.convertPages,
                            id = record.id,
                            preparsed = true,
                            targetPath = record.targetPath,
                        )
                    }
                if (!isAdded) return@fetchPlasoFileList
                requireActivity().runOnUiThread { adapter.submit(list) }
            },
            onFailure = { e ->
                Log.e(TAG, "fetchPlasoList failure", e)
            },
        )
    }

    private fun handleItemClick(item: FileItem) {
        Log.i(
            TAG,
            "[PreParsedInsert] click title=${item.title}, url=${item.url}, targetPath=${item.targetPath}, " +
                "id=${item.id}, boardNull=${DemoApp.upimeBoard == null}",
        )
        if (item.targetPath.isBlank()) {
            Log.w(TAG, "[PreParsedInsert] abort: targetPath blank")
            Toast.makeText(requireContext(), R.string.preparsed_insert_missing_target_path, Toast.LENGTH_SHORT)
                .show()
            return
        }
        val extension = if (item.url.isNotBlank()) {
            item.url.substringAfterLast('.', "").lowercase()
        } else {
            item.title.substringAfterLast('.', "").lowercase()
        }
        val insertType = when (extension) {
            "pdf" -> UpimeObject.TYPE_PDF
            "doc", "docx" -> UpimeObject.TYPE_WORD
            "xls", "xlsx" -> UpimeObject.TYPE_EXCEL
            "ppt", "pptx" -> UpimeObject.TYPE_I_SPRING_PPT
            else -> UpimeObject.TYPE_PDF
        }
        Log.i(
            TAG,
            "[PreParsedInsert] extension='$extension' (titleExt='${item.title.substringAfterLast('.', "").lowercase()}') " +
                "insertType=$insertType",
        )
        if (insertType != UpimeObject.TYPE_PDF &&
            insertType != UpimeObject.TYPE_WORD &&
            insertType != UpimeObject.TYPE_EXCEL &&
            insertType != UpimeObject.TYPE_I_SPRING_PPT &&
            insertType != UpimeObject.TYPE_PPT &&
            insertType != UpimeObject.TYPE_DX_PPT
        ) {
            Toast.makeText(requireContext(), R.string.preparsed_insert_unsupported_type, Toast.LENGTH_SHORT)
                .show()
            return
        }
        val board = DemoApp.upimeBoard
        if (board == null) {
            Log.w(TAG, "[PreParsedInsert] abort: DemoApp.upimeBoard is null")
            Toast.makeText(requireContext(), R.string.preparsed_insert_no_board, Toast.LENGTH_SHORT).show()
            return
        }
        Log.i(TAG, "[PreParsedInsert] board=${board.javaClass.name}, calling PlasoBoardCompat")
        val ok = PlasoBoardCompat.insertPreParsedDocument(board, item.targetPath, item.title, insertType)
        Log.i(TAG, "[PreParsedInsert] PlasoBoardCompat returned $ok")
        if (!ok) {
            Toast.makeText(requireContext(), R.string.preparsed_insert_failed, Toast.LENGTH_SHORT).show()
            return
        }
        requireActivity().finish()
    }

    companion object {
        private const val TAG = "PlasoCloudFileListFragment"
    }
}