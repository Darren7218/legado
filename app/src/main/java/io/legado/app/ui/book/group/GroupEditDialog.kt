package io.legado.app.ui.book.group

import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.viewModels
import androidx.lifecycle.lifecycleScope
import io.legado.app.R
import io.legado.app.base.BaseDialogFragment
import io.legado.app.data.appDb
import io.legado.app.data.entities.BookGroup
import io.legado.app.databinding.DialogBookGroupEditBinding
import io.legado.app.lib.dialogs.alert
import io.legado.app.lib.dialogs.selector
import io.legado.app.lib.theme.primaryColor
import io.legado.app.ui.file.HandleFileContract
import io.legado.app.utils.FileUtils
import io.legado.app.utils.MD5Utils
import io.legado.app.utils.externalFiles
import io.legado.app.utils.gone
import io.legado.app.utils.inputStream
import io.legado.app.utils.readUriAsync
import io.legado.app.utils.setLayout
import io.legado.app.utils.toastOnUi
import io.legado.app.utils.viewbindingdelegate.viewBinding
import io.legado.app.utils.visible
import kotlinx.coroutines.Dispatchers.IO
import kotlinx.coroutines.Dispatchers.Main
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import splitties.init.appCtx
import splitties.views.onClick
import java.io.FileOutputStream
import kotlin.collections.contains

class GroupEditDialog() : BaseDialogFragment(R.layout.dialog_book_group_edit) {

    constructor(bookGroup: BookGroup? = null) : this() {
        arguments = Bundle().apply {
            putParcelable("group", bookGroup?.copy())
        }
    }

    private val binding by viewBinding(DialogBookGroupEditBinding::bind)
    private val viewModel by viewModels<GroupViewModel>()
    private var bookGroup: BookGroup? = null
    private val selectImage = registerForActivityResult(HandleFileContract()) {
        val uri = it.uri ?: return@registerForActivityResult
        if (uri.scheme?.lowercase() in listOf("http", "https")) {
            binding.ivCover.load(uri.toString())
            return@registerForActivityResult
        }
        readUriAsync(
            uri,
            onError = { appCtx.toastOnUi(it.localizedMessage) }
        ) { fileDoc, inputStream ->
            val appContext = context?.applicationContext ?: appCtx
            var file = appContext.externalFiles
            val suffix = if (fileDoc.name.contains(".9.png", true)) {
                ".9.png"
            } else {
                "." + fileDoc.name.substringAfterLast(".")
            }
            val fileName = uri.inputStream(appContext).getOrThrow().use { tmp ->
                MD5Utils.md5Encode(tmp) + suffix
            }
            file = FileUtils.createFileIfNotExist(file, "covers", fileName)
            FileOutputStream(file).use { outputStream ->
                inputStream.copyTo(outputStream)
            }
            withContext(Main) {
                if (isAdded && view != null) {
                    binding.ivCover.load(file.absolutePath)
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        setLayout(0.9f, ViewGroup.LayoutParams.WRAP_CONTENT)
    }

    override fun onFragmentCreated(view: View, savedInstanceState: Bundle?) {
        binding.toolBar.setBackgroundColor(primaryColor)
        bookGroup = arguments?.let {
            androidx.core.os.BundleCompat.getParcelable(it, "group", BookGroup::class.java)
        }
        bookGroup?.let {
            binding.btnDelete.visible(it.groupId > 0 || it.groupId == Long.MIN_VALUE)
            binding.tieGroupName.setText(it.groupName)
            binding.ivCover.load(it.cover)
            if (it.bookSort + 1 !in 0..<binding.spSort.count) {
                it.bookSort = -1
            }
            binding.spSort.setSelection(it.bookSort + 1)
            binding.cbEnableRefresh.isChecked = it.enableRefresh
            binding.cbEnableOnlyRead.isChecked = it.onlyUpdateRead
        } ?: let {
            binding.toolBar.title = getString(R.string.add_group)
            binding.btnDelete.gone()
            binding.ivCover.load()
        }
        binding.run {
            ivCover.onClick {
                if (!bookGroup?.cover.isNullOrEmpty()) {
                    val actions = arrayListOf(
                        getString(R.string.select_image),
                        getString(R.string.delete)
                    )
                    context?.selector(items = actions) { _, i ->
                        when (i) {
                            0 -> selectImage.launch {
                                mode = HandleFileContract.IMAGE
                            }
                            1 -> binding.ivCover.load()
                        }
                    }
                } else {
                    selectImage.launch {
                        mode = HandleFileContract.IMAGE
                    }
                }
            }
            btnCancel.onClick {
                dismiss()
            }
            btnOk.onClick {
                val groupName = tieGroupName.text?.toString()
                if (groupName.isNullOrEmpty()) {
                    toastOnUi("分组名称不能为空")
                    return@onClick
                }
                val bookSort = binding.spSort.selectedItemPosition - 1
                val coverPath = binding.ivCover.bitmapPath
                val enableRefresh = binding.cbEnableRefresh.isChecked
                val onlyUpdateRead = binding.cbEnableOnlyRead.isChecked
                val existingGroup = bookGroup
                if (existingGroup != null) {
                    existingGroup.groupName = groupName
                    existingGroup.cover = coverPath
                    existingGroup.bookSort = bookSort
                    existingGroup.enableRefresh = enableRefresh
                    existingGroup.onlyUpdateRead = onlyUpdateRead
                    viewModel.upGroup(existingGroup) {
                        dismiss()
                    }
                } else {
                    btnOk.isEnabled = false
                    viewLifecycleOwner.lifecycleScope.launch {
                        val atGroupLimit = withContext(IO) {
                            bookGroup == null && !appDb.bookGroupDao.canAddGroup
                        }
                        if (!isAdded || this@GroupEditDialog.view == null) return@launch
                        btnOk.isEnabled = true
                        if (atGroupLimit) {
                            toastOnUi("分组已达上限(63个)")
                            return@launch
                        }
                        viewModel.addGroup(
                            groupName,
                            bookSort,
                            enableRefresh,
                            onlyUpdateRead,
                            coverPath
                        ) {
                            dismiss()
                        }
                    }
                }
            }
            btnDelete.onClick {
                deleteGroup {
                    bookGroup?.let {
                        viewModel.delGroup(it) {
                            dismiss()
                        }
                    }
                }
            }
        }
    }

    private fun deleteGroup(ok: () -> Unit) {
        alert(R.string.delete, R.string.sure_del) {
            yesButton {
                ok.invoke()
            }
            noButton()
        }
    }

}
