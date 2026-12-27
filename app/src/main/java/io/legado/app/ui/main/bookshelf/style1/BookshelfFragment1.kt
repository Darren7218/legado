package io.legado.app.ui.main.bookshelf.style1

import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import androidx.appcompat.widget.SearchView
import androidx.fragment.app.Fragment
import androidx.viewpager2.adapter.FragmentStateAdapter
import com.google.android.material.tabs.TabLayout
import com.google.android.material.tabs.TabLayoutMediator
import io.legado.app.R
import io.legado.app.data.appDb
import io.legado.app.data.entities.Book
import io.legado.app.data.entities.BookGroup
import io.legado.app.databinding.FragmentBookshelf1Binding
import io.legado.app.help.config.AppConfig
import io.legado.app.lib.theme.accentColor
import io.legado.app.lib.theme.primaryColor
import io.legado.app.ui.book.group.GroupEditDialog
import io.legado.app.ui.book.search.SearchActivity
import io.legado.app.ui.main.bookshelf.BaseBookshelfFragment
import io.legado.app.ui.main.bookshelf.style1.books.BooksFragment
import io.legado.app.utils.isCreated
import io.legado.app.utils.setEdgeEffectColor
import io.legado.app.utils.showDialogFragment
import io.legado.app.utils.toastOnUi
import io.legado.app.utils.viewbindingdelegate.viewBinding
import kotlin.collections.set

/**
 * 书架界面
 */
class BookshelfFragment1() : BaseBookshelfFragment(R.layout.fragment_bookshelf1),
    TabLayout.OnTabSelectedListener,
    SearchView.OnQueryTextListener {

    constructor(position: Int) : this() {
        val bundle = Bundle()
        bundle.putInt("position", position)
        arguments = bundle
    }

    private val binding by viewBinding(FragmentBookshelf1Binding::bind)
    private val adapter by lazy { TabFragmentPageAdapter() }
    private var tabLayoutMediator: TabLayoutMediator? = null
    private val tabLayout: TabLayout
        get() = binding.titleBar.findViewById(R.id.tab_layout)
    private val bookGroups = mutableListOf<BookGroup>()
    private val fragmentMap = hashMapOf<Long, BooksFragment>()

    private fun findBooksFragment(id: Long): BooksFragment? {
        return (childFragmentManager.findFragmentByTag("f$id") as? BooksFragment)
            ?: fragmentMap[id]
    }
    override val groupId: Long get() = selectedGroup?.groupId ?: 0

    override val books: List<Book>
        get() {
            return findBooksFragment(groupId)?.getBooks() ?: emptyList()
        }

    override var onlyUpdateRead = false
    override fun onFragmentCreated(view: View, savedInstanceState: Bundle?) {
        setSupportToolbar(binding.titleBar.toolbar)
        bindShelfHeader(binding.shelfHeader)
        initView()
        initBookGroupData()
    }

    private val selectedGroup: BookGroup?
        get() = bookGroups.getOrNull(tabLayout.selectedTabPosition)

    private fun initView() {
        binding.viewPagerBookshelf.setEdgeEffectColor(primaryColor)
        tabLayout.isTabIndicatorFullWidth = false
        tabLayout.tabMode = TabLayout.MODE_SCROLLABLE
        tabLayout.setSelectedTabIndicatorColor(requireContext().accentColor)
        binding.viewPagerBookshelf.offscreenPageLimit = 1
        binding.viewPagerBookshelf.adapter = adapter
        tabLayoutMediator = TabLayoutMediator(tabLayout, binding.viewPagerBookshelf) { tab, position ->
            val group = bookGroups.getOrNull(position)
            tab.text = group?.groupName.orEmpty()
            if (group != null) {
                tab.view.setOnLongClickListener {
                    showDialogFragment(GroupEditDialog(group))
                    true
                }
            }
        }.also { it.attach() }
    }

    override fun onQueryTextSubmit(query: String?): Boolean {
        SearchActivity.start(requireContext(), query)
        return false
    }

    override fun onQueryTextChange(newText: String?): Boolean {
        return false
    }

    @Synchronized
    override fun upGroup(data: List<BookGroup>) {
        if (data.isEmpty()) {
            viewModel.execute {
                appDb.bookGroupDao.enableGroup(BookGroup.IdAll)
            }
        } else {
            if (data != bookGroups) {
                bookGroups.clear()
                bookGroups.addAll(data)
                adapter.notifyDataSetChanged()
                syncLiveGroupFragments()
                selectLastTab()
            }
        }
    }

    private fun syncLiveGroupFragments() {
        bookGroups.forEach { group ->
            val fragment = findBooksFragment(group.groupId) ?: return@forEach
            val bookSort = group.getRealBookSort()
            fragment.setEnableRefresh(group.enableRefresh)
            if (fragment.bookSort != bookSort) {
                fragment.upBookSort(bookSort)
            }
        }
    }

    override fun upSort() {
        syncLiveGroupFragments()
        adapter.notifyDataSetChanged()
    }

    private fun selectLastTab() {
        tabLayout.post {
            if (!isAdded || view == null) return@post
            tabLayout.removeOnTabSelectedListener(this)
            val targetPos = AppConfig.saveTabPosition.coerceIn(0, (tabLayout.tabCount - 1).coerceAtLeast(0))
            tabLayout.getTabAt(targetPos)?.select()
            tabLayout.addOnTabSelectedListener(this)
            onlyUpdateRead = selectedGroup?.onlyUpdateRead == true
        }
    }

    override fun onTabReselected(tab: TabLayout.Tab) {
        selectedGroup?.let { group ->
            findBooksFragment(group.groupId)?.let {
                toastOnUi("${group.groupName}(${it.getBooksCount()})")
            }
        }
    }

    override fun onTabUnselected(tab: TabLayout.Tab) = Unit

    override fun onTabSelected(tab: TabLayout.Tab) {
        AppConfig.saveTabPosition = tab.position
        onlyUpdateRead = selectedGroup?.onlyUpdateRead == true
    }

    override fun gotoTop() {
        findBooksFragment(groupId)?.gotoTop()
    }

    override fun onDestroyView() {
        tabLayoutMediator?.detach()
        tabLayoutMediator = null
        tabLayout.removeOnTabSelectedListener(this)
        fragmentMap.clear()
        super.onDestroyView()
    }

    private inner class TabFragmentPageAdapter :
        FragmentStateAdapter(childFragmentManager, viewLifecycleOwner.lifecycle) {

        override fun getItemCount(): Int {
            return bookGroups.size
        }

        override fun getItemId(position: Int): Long {
            return bookGroups[position].groupId
        }

        override fun containsItem(itemId: Long): Boolean {
            return bookGroups.any { it.groupId == itemId }
        }

        override fun createFragment(position: Int): Fragment {
            val group = bookGroups[position]
            onlyUpdateRead = group.onlyUpdateRead
            return BooksFragment(position, group).also {
                fragmentMap[group.groupId] = it
            }
        }

    }
}
