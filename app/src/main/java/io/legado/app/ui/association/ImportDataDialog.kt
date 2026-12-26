package io.legado.app.ui.association

import android.app.Dialog
import android.content.DialogInterface
import android.net.Uri
import android.os.Bundle
import androidx.appcompat.app.AlertDialog
import androidx.core.net.toUri
import androidx.fragment.app.DialogFragment
import androidx.fragment.app.activityViewModels
import io.legado.app.R
import io.legado.app.utils.FileDoc

/** Confirmation for shared book lists and backups, with the existing import/restore operations. */
class ImportDataDialog() : DialogFragment() {
    constructor(type: String, source: String) : this() {
        arguments = Bundle().apply {
            putString("type", type)
            putString("source", source)
        }
    }

    private val viewModel by activityViewModels<FileAssociationViewModel>()

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val args = arguments
        val type = args?.getString("type")
        val source = args?.getString("source")
        if (type.isNullOrBlank() || source.isNullOrBlank()) {
            dismissAllowingStateLoss()
            return AlertDialog.Builder(requireContext())
                .setNegativeButton(R.string.cancel, null)
                .create()
        }
        val backup = type == "backup"
        val uri = source.toUri()
        val name = FileDoc.fromUri(uri, false).name
        val alert = AlertDialog.Builder(requireContext())
            .setTitle(if (backup) R.string.restore_confirmation else R.string.import_bookshelf)
            .setMessage(if (backup) "$name\n${getString(R.string.restore_message)}" else name)
            .setPositiveButton(R.string.ok, null)
            .setNegativeButton(R.string.cancel, null)
            .create()
        viewModel.importingData.observe(this) { importing ->
            isCancelable = !importing
            alert.getButton(AlertDialog.BUTTON_POSITIVE)?.isEnabled = !importing
            alert.getButton(AlertDialog.BUTTON_NEGATIVE)?.isEnabled = !importing
            if (importing) alert.setMessage(getString(R.string.importing))
        }
        viewModel.importedData.observe(this) { imported ->
            if (imported) dismissAllowingStateLoss()
        }
        return alert
    }

    override fun onStart() {
        super.onStart()
        val type = arguments?.getString("type") ?: return dismissAllowingStateLoss()
        val source = arguments?.getString("source") ?: return dismissAllowingStateLoss()
        val alert = requireDialog() as AlertDialog
        alert.getButton(AlertDialog.BUTTON_POSITIVE)?.setOnClickListener {
            viewModel.importData(type, source)
        }
    }

    override fun onDismiss(dialog: DialogInterface) {
        super.onDismiss(dialog)
        if (activity?.isChangingConfigurations != true) activity?.finish()
    }
}
