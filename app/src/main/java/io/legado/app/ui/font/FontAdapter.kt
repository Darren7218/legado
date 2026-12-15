package io.legado.app.ui.font

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.util.LruCache
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import io.legado.app.R
import io.legado.app.base.adapter.ItemViewHolder
import io.legado.app.base.adapter.RecyclerAdapter
import io.legado.app.constant.AppLog
import io.legado.app.databinding.ItemFontBinding
import io.legado.app.lib.theme.accentColor
import io.legado.app.utils.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class FontItem(
    val doc: FileDoc,
    val privateFolder: Boolean,
)

class FontAdapter(context: Context, private val curFilePath: String, val callBack: CallBack) :
    RecyclerAdapter<FontItem, ItemFontBinding>(context) {

    private val loadScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val typefaceCache = LruCache<String, Typeface>(24)
    private val cardCornerRadius = 4.dpToPx().toFloat()
    private val selectedStrokeWidth = 2.dpToPx()
    private val selectedStrokeColor = context.accentColor

    override fun getViewBinding(parent: ViewGroup): ItemFontBinding {
        return ItemFontBinding.inflate(inflater, parent, false)
    }

    override fun convert(
        holder: ItemViewHolder,
        binding: ItemFontBinding,
        item: FontItem,
        payloads: MutableList<Any>
    ) {
        val doc = item.doc
        val cacheKey = doc.toString()
        binding.run {
            tvFont.tag = cacheKey
            val cachedTypeface = typefaceCache.get(cacheKey)
            if (cachedTypeface != null) {
                tvFont.typeface = cachedTypeface
            } else {
                tvFont.typeface = Typeface.DEFAULT
                loadScope.launch {
                    val loaded = withContext(Dispatchers.IO) {
                        loadTypeface(doc)
                    }
                    typefaceCache.put(cacheKey, loaded)
                    if (tvFont.tag == cacheKey) {
                        tvFont.typeface = loaded
                    }
                }
            }
            tvFont.text = context.getString(
                if (item.privateFolder) R.string.font_item_private else R.string.font_item_external,
                doc.name,
            )
            val selected = cacheKey == curFilePath
            ivChecked.visible(selected)
            val background = (rootCard.background as? GradientDrawable) ?: GradientDrawable().also {
                it.cornerRadius = cardCornerRadius
                it.setColor(Color.TRANSPARENT)
                rootCard.background = it
            }
            background.setStroke(if (selected) selectedStrokeWidth else 0, selectedStrokeColor)
        }
    }

    private fun loadTypeface(doc: FileDoc): Typeface {
        return kotlin.runCatching {
            if (doc.isContentScheme) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.contentResolver
                        .openFileDescriptor(doc.uri, "r")?.use {
                            Typeface.Builder(it.fileDescriptor).build()
                        }
                } else {
                    Typeface.createFromFile(RealPathUtil.getPath(context, doc.uri))
                }
            } else {
                Typeface.createFromFile(doc.uri.path!!)
            }
        }.onFailure {
            it.printOnDebug()
            AppLog.put("读取字体 ${doc.name} 出错\n${it.localizedMessage}", it, true)
        }.getOrNull() ?: Typeface.DEFAULT
    }

    override fun onDetachedFromRecyclerView(recyclerView: RecyclerView) {
        super.onDetachedFromRecyclerView(recyclerView)
        loadScope.coroutineContext.cancelChildren()
    }

    override fun registerListener(holder: ItemViewHolder, binding: ItemFontBinding) {
        holder.itemView.setOnClickListener {
            getItem(holder.layoutPosition)?.let {
                callBack.onFontSelect(it.doc)
            }
        }
    }

    interface CallBack {
        fun onFontSelect(docItem: FileDoc)
    }
}
