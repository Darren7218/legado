package io.legado.app.ui.main.bookshelf.style1.books

import android.content.Context
import android.os.Bundle
import androidx.lifecycle.Lifecycle
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.RecyclerView
import androidx.viewbinding.ViewBinding
import io.legado.app.R
import io.legado.app.base.adapter.DiffRecyclerAdapter
import io.legado.app.base.adapter.ItemViewHolder
import io.legado.app.data.entities.Book
import splitties.views.onLongClick

abstract class BaseBooksAdapter<VB : ViewBinding>(context: Context) :
    DiffRecyclerAdapter<Book, VB>(context) {

    var viewLifecycle: Lifecycle? = null

    override val keepScrollPosition = true

    override val diffItemCallback: DiffUtil.ItemCallback<Book> =
        object : DiffUtil.ItemCallback<Book>() {

            override fun areItemsTheSame(oldItem: Book, newItem: Book): Boolean {
                return oldItem.name == newItem.name
                        && oldItem.author == newItem.author
            }

            override fun areContentsTheSame(oldItem: Book, newItem: Book): Boolean {
                return when {
                    oldItem.durChapterTime != newItem.durChapterTime -> false
                    oldItem.name != newItem.name -> false
                    oldItem.author != newItem.author -> false
                    oldItem.durChapterTitle != newItem.durChapterTitle -> false
                    oldItem.latestChapterTitle != newItem.latestChapterTitle -> false
                    oldItem.lastCheckCount != newItem.lastCheckCount -> false
                    oldItem.getDisplayCover() != newItem.getDisplayCover() -> false
                    oldItem.getUnreadChapterNum() != newItem.getUnreadChapterNum() -> false
                    else -> true
                }
            }

            override fun getChangePayload(oldItem: Book, newItem: Book): Any? {
                val bundle = Bundle()
                if (oldItem.name != newItem.name) {
                    bundle.putString("name", newItem.name)
                }
                if (oldItem.author != newItem.author) {
                    bundle.putString("author", newItem.author)
                }
                if (oldItem.durChapterTitle != newItem.durChapterTitle) {
                    bundle.putString("dur", newItem.durChapterTitle)
                }
                if (oldItem.latestChapterTitle != newItem.latestChapterTitle) {
                    bundle.putString("last", newItem.latestChapterTitle)
                }
                if (oldItem.getDisplayCover() != newItem.getDisplayCover()) {
                    bundle.putString("cover", newItem.getDisplayCover())
                }
                if (oldItem.lastCheckCount != newItem.lastCheckCount
                    || oldItem.durChapterTime != newItem.durChapterTime
                    || oldItem.getUnreadChapterNum() != newItem.getUnreadChapterNum()
                    || oldItem.lastCheckCount != newItem.lastCheckCount
                ) {
                    bundle.putBoolean("refresh", true)
                }
                if (oldItem.latestChapterTime != newItem.latestChapterTime) {
                    bundle.putBoolean("lastUpdateTime", true)
                }
                if (bundle.isEmpty) return null
                return bundle
            }

        }

    protected fun bindClickOwner(holder: ItemViewHolder) {
        holder.itemView.setTag(R.id.tag_bookshelf_adapter, this)
    }

    protected fun registerBookClickListeners(holder: ItemViewHolder) {
        holder.itemView.setOnClickListener { view ->
            val owner = (holder.bindingAdapter as? BaseBooksAdapter<*>)
                ?: (view.getTag(R.id.tag_bookshelf_adapter) as? BaseBooksAdapter<*>)
                ?: return@setOnClickListener
            val position = holder.bindingAdapterPosition
                .takeIf { it != RecyclerView.NO_POSITION }
                ?: holder.layoutPosition
            if (position == RecyclerView.NO_POSITION) return@setOnClickListener
            owner.getItem(position)?.let { owner.onBookClick(it) }
        }
        holder.itemView.onLongClick {
            val owner = (holder.bindingAdapter as? BaseBooksAdapter<*>)
                ?: (holder.itemView.getTag(R.id.tag_bookshelf_adapter) as? BaseBooksAdapter<*>)
                ?: return@onLongClick
            val position = holder.bindingAdapterPosition
                .takeIf { it != RecyclerView.NO_POSITION }
                ?: holder.layoutPosition
            if (position == RecyclerView.NO_POSITION) return@onLongClick
            owner.getItem(position)?.let { owner.onBookLongClick(it) }
        }
    }

    protected abstract fun onBookClick(book: Book)

    protected abstract fun onBookLongClick(book: Book)

    override fun onViewRecycled(holder: ItemViewHolder) {
        super.onViewRecycled(holder)
        holder.itemView.setTag(R.id.tag_bookshelf_adapter, null)
    }

    fun notification(bookUrl: String) {
        getItems().forEachIndexed { i, it ->
            if (it.bookUrl == bookUrl) {
                notifyItemChanged(i, Bundle().apply {
                    putString("refresh", null)
                    putString("lastUpdateTime", null)
                })
                return
            }
        }
    }

    fun upLastUpdateTime() {
        notifyItemRangeChanged(0, itemCount, Bundle().apply {
            putString("lastUpdateTime", null)
        })
    }

    interface CallBack {
        fun open(book: Book)
        fun openBookInfo(book: Book)
        fun isUpdate(bookUrl: String): Boolean
    }
}
