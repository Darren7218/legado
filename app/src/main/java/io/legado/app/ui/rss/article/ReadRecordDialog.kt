package io.legado.app.ui.rss.article

import android.content.Context
import android.os.Bundle
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.Toolbar
import androidx.fragment.app.viewModels
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import io.legado.app.R
import io.legado.app.base.BaseDialogFragment
import io.legado.app.base.adapter.ItemViewHolder
import io.legado.app.base.adapter.RecyclerAdapter
import io.legado.app.data.entities.RssReadRecord
import io.legado.app.databinding.DialogRecyclerViewBinding
import io.legado.app.databinding.ItemRssReadRecordBinding
import io.legado.app.help.config.AppConfig
import io.legado.app.lib.dialogs.alert
import io.legado.app.lib.theme.primaryColor
import io.legado.app.ui.rss.read.ReadRss
import io.legado.app.utils.applyTint
import io.legado.app.utils.setLayout
import io.legado.app.utils.viewbindingdelegate.viewBinding
import kotlinx.coroutines.Dispatchers.IO
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class ReadRecordDialog() : BaseDialogFragment(R.layout.dialog_recycler_view),
    Toolbar.OnMenuItemClickListener {

    constructor(origin: String?) : this() {
        arguments = Bundle().apply {
            putString("origin", origin)
        }
    }

    private val origin: String? get() = arguments?.getString("origin")
    private val viewModel by viewModels<RssSortViewModel>()
    private val binding by viewBinding(DialogRecyclerViewBinding::bind)
    private val adapter by lazy {
        ReadRecordAdapter(requireContext())
    }

    override fun onStart() {
        super.onStart()
        setLayout(0.9f, ViewGroup.LayoutParams.WRAP_CONTENT)
    }

    override fun onFragmentCreated(view: View, savedInstanceState: Bundle?) {
        binding.run {
            toolBar.setBackgroundColor(primaryColor)
            toolBar.setTitle(R.string.read_record)
            toolBar.inflateMenu(R.menu.rss_read_record)
            toolBar.menu.applyTint(requireContext())
            toolBar.menu.findItem(R.id.menu_more)?.isVisible = origin.isNullOrBlank()
            toolBar.menu.findItem(R.id.menu_enable_record)?.isChecked = AppConfig.enableRssReadRecord
            toolBar.setOnMenuItemClickListener(this@ReadRecordDialog)
            recyclerView.layoutManager = LinearLayoutManager(requireContext())
            recyclerView.adapter = adapter
        }
        adapter.setOnRecordClickListener(object : OnRecordClickListener {
            override fun onRecordClick(record: RssReadRecord?) {
                val hostActivity = activity as? AppCompatActivity ?: return
                record?.let { ReadRss.readRss(hostActivity, it) }
            }
        })
        viewLifecycleOwner.lifecycleScope.launch {
            val records = withContext(IO) { viewModel.getRecords(origin) }
            if (!isAdded || getView() == null) return@launch
            adapter.setItems(records)
        }
    }

    override fun onMenuItemClick(item: MenuItem?): Boolean {
        when (item?.itemId) {
            R.id.menu_clear -> {
                viewLifecycleOwner.lifecycleScope.launch {
                    val countRead = withContext(IO) { viewModel.countRecords(origin) }
                    if (!isAdded || getView() == null) return@launch
                    alert(R.string.draw) {
                        setMessage(getString(R.string.sure_del) + "\n" + countRead + " " + getString(R.string.read_record))
                        noButton()
                        yesButton {
                            viewModel.deleteAllRecord(origin)
                            adapter.clearItems()
                        }
                    }
                }
            }

            R.id.menu_enable_record -> {
                item.isChecked = !item.isChecked
                AppConfig.enableRssReadRecord = item.isChecked
            }
        }
        return true
    }

    inner class ReadRecordAdapter(context: Context) :
        RecyclerAdapter<RssReadRecord, ItemRssReadRecordBinding>(context) {

        private var recordClickListener: OnRecordClickListener? = null
        fun setOnRecordClickListener(listener: OnRecordClickListener) {
            this.recordClickListener = listener
        }

        override fun getViewBinding(parent: ViewGroup): ItemRssReadRecordBinding {
            return ItemRssReadRecordBinding.inflate(inflater, parent, false)
        }

        override fun convert(
            holder: ItemViewHolder,
            binding: ItemRssReadRecordBinding,
            item: RssReadRecord,
            payloads: MutableList<Any>
        ) {
            binding.textTitle.text = item.title
            binding.textRecord.text = item.record
        }

        override fun registerListener(holder: ItemViewHolder, binding: ItemRssReadRecordBinding) {
            binding.textTitle.setOnClickListener {
                recordClickListener?.onRecordClick(getItem(holder.bindingAdapterPosition))
                dismiss()
            }
        }

    }

    interface OnRecordClickListener {
        fun onRecordClick(record: RssReadRecord?)
    }

}
