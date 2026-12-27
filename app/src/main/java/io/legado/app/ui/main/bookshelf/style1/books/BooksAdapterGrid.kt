package io.legado.app.ui.main.bookshelf.style1.books

import android.content.Context
import android.os.Bundle
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.viewbinding.ViewBinding
import io.legado.app.base.adapter.ItemViewHolder
import io.legado.app.data.entities.Book
import io.legado.app.databinding.ItemBookshelfGrid2Binding
import io.legado.app.databinding.ItemBookshelfGridBinding
import io.legado.app.help.book.isLocal
import io.legado.app.help.config.AppConfig
import io.legado.app.ui.main.bookshelf.updateBookshelfReadProgress
import io.legado.app.utils.gone
import io.legado.app.utils.invisible
import io.legado.app.utils.visible

class BooksAdapterGrid(
    context: Context,
    private val callBack: CallBack,
    private val fragment: Fragment? = null,
    lifecycle: Lifecycle? = null,
) :
    BaseBooksAdapter<ViewBinding>(context) {

    init {
        viewLifecycle = lifecycle
    }
    private val showBookname = AppConfig.showBookname
    override fun getViewBinding(parent: ViewGroup): ViewBinding {
        return when (showBookname) {
            2 -> ItemBookshelfGrid2Binding.inflate(inflater, parent, false)
            else -> ItemBookshelfGridBinding.inflate(inflater, parent, false)
        }
    }

    override fun convert(
        holder: ItemViewHolder,
        binding: ViewBinding,
        item: Book,
        payloads: MutableList<Any>
    ) {
        bindClickOwner(holder)
        when (binding) {
            is ItemBookshelfGridBinding -> binding.run {
                if (payloads.isEmpty()) {
                    if (showBookname == 0) {
                        tvName.visible()
                        tvName.text = item.name
                    } else {
                        tvName.gone()
                    }
                    ivCover.load(item, false, fragment, viewLifecycle)
                    upRefresh(binding, item)
                } else {
                    for (i in payloads.indices) {
                        val bundle = payloads[i] as? Bundle ?: continue
                        bundle.keySet().forEach {
                            when (it) {
                                "name" -> tvName.text = item.name
                                "cover" -> ivCover.load(
                                    item,
                                    false,
                                    fragment,
                                    viewLifecycle
                                )

                                "refresh" -> upRefresh(binding, item)
                            }
                        }
                    }
                }
            }
            is ItemBookshelfGrid2Binding -> binding.run {
                if (payloads.isEmpty()) {
                    tvName.text = item.name
                    ivCover.load(item, false, fragment, viewLifecycle)
                    upRefresh(binding, item)
                } else {
                    for (i in payloads.indices) {
                        val bundle = payloads[i] as? Bundle ?: continue
                        bundle.keySet().forEach {
                            when (it) {
                                "name" -> tvName.text = item.name
                                "cover" -> ivCover.load(
                                    item,
                                    false,
                                    fragment,
                                    viewLifecycle
                                )

                                "refresh" -> upRefresh(binding, item)
                            }
                        }
                    }
                }
            }
        }

    }

    private fun upRefresh(binding: ViewBinding, item: Book) {
        when (binding) {
            is ItemBookshelfGridBinding -> binding.run {
                pbReadProgress.updateBookshelfReadProgress(item)
                if (!item.isLocal && callBack.isUpdate(item.bookUrl)) {
                    bvUnread.invisible()
                    rlLoading.visible()
                } else {
                    rlLoading.inVisible()
                    if (AppConfig.showUnread) {
                        bvUnread.setBadgeCount(item.getUnreadChapterNum())
                        bvUnread.setHighlight(item.lastCheckCount > 0)
                    } else {
                        bvUnread.invisible()
                    }
                }
            }
            is ItemBookshelfGrid2Binding -> binding.run {
                pbReadProgress.updateBookshelfReadProgress(item)
                if (!item.isLocal && callBack.isUpdate(item.bookUrl)) {
                    bvUnread.invisible()
                    rlLoading.visible()
                } else {
                    rlLoading.inVisible()
                    if (AppConfig.showUnread) {
                        bvUnread.setBadgeCount(item.getUnreadChapterNum())
                        bvUnread.setHighlight(item.lastCheckCount > 0)
                    } else {
                        bvUnread.invisible()
                    }
                }
            }
        }
    }

    override fun registerListener(holder: ItemViewHolder, binding: ViewBinding) {
        registerBookClickListeners(holder)
    }

    override fun onBookClick(book: Book) {
        callBack.open(book)
    }

    override fun onBookLongClick(book: Book) {
        callBack.openBookInfo(book)
    }
}
