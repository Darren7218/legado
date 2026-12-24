package io.legado.app.ui.about

import android.content.Context
import android.graphics.Color
import android.os.Bundle
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.view.Menu
import android.view.MenuItem
import android.view.ViewGroup
import android.widget.ImageView
import androidx.appcompat.widget.SearchView
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import com.bumptech.glide.load.resource.bitmap.CenterCrop
import com.bumptech.glide.load.resource.bitmap.RoundedCorners
import com.bumptech.glide.request.RequestOptions
import io.legado.app.R
import io.legado.app.constant.BookType
import io.legado.app.constant.PreferKey
import io.legado.app.base.BaseActivity
import io.legado.app.base.adapter.ItemViewHolder
import io.legado.app.base.adapter.RecyclerAdapter
import io.legado.app.data.appDb
import io.legado.app.data.entities.Book
import io.legado.app.data.entities.ReadRecordShow
import io.legado.app.data.entities.ReadRecordAuthors
import io.legado.app.databinding.ActivityReadRecordBinding
import io.legado.app.databinding.ItemReadRecordDisplayBinding
import io.legado.app.help.book.ReadRecordCoverCache
import io.legado.app.help.book.addType
import io.legado.app.help.book.isNotShelf
import io.legado.app.help.book.update
import io.legado.app.help.config.AppConfig
import io.legado.app.help.config.LocalConfig
import io.legado.app.help.glide.ImageLoader
import io.legado.app.help.glide.OkHttpModelLoader
import io.legado.app.lib.dialogs.alert
import io.legado.app.lib.theme.primaryTextColor
import io.legado.app.lib.theme.accentColor
import io.legado.app.lib.theme.backgroundColor
import io.legado.app.ui.book.search.SearchActivity
import io.legado.app.utils.applyNavigationBarPadding
import io.legado.app.utils.applyTint
import io.legado.app.utils.ColorUtils
import io.legado.app.utils.dpToPx
import io.legado.app.utils.getCompatDrawable
import io.legado.app.utils.getInt
import io.legado.app.utils.getPrefString
import io.legado.app.utils.putInt
import io.legado.app.utils.startActivityForBook
import io.legado.app.utils.showDialogFragment
import androidx.core.os.bundleOf
import io.legado.app.utils.viewbindingdelegate.viewBinding
import kotlinx.coroutines.Dispatchers.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Locale

internal fun formatDuring(mss: Long, useDays: Boolean = false, showSeconds: Boolean = true): String {
    val totalHours = mss / (1000 * 60 * 60)
    val days = if (useDays) totalHours / 24 else 0
    val hours = if (useDays) totalHours % 24 else totalHours
    val minutes = mss % (1000 * 60 * 60) / (1000 * 60)
    val seconds = mss % (1000 * 60) / 1000
    val h = if (hours > 0) "${hours}小时" else ""
    val d = if (days > 0) "${days}天" else ""
    val m = if (minutes > 0) "${minutes}分钟" else ""
    val s = if (showSeconds && seconds > 0) "${seconds}秒" else ""
    return "$d$h$m$s".ifBlank { if (showSeconds) "0秒" else "0分钟" }
}

class ReadRecordActivity : BaseActivity<ActivityReadRecordBinding>() {

    private val adapter by lazy { RecordAdapter(this) }
    private var dataJob: Job? = null
    private var booksByIdentity: Map<Pair<String, String>, Book> = emptyMap()
    private var sortMode
        get() = LocalConfig.getInt("readRecordSort", READ_RECORD_SORT_LAST_READ)
        set(value) {
            LocalConfig.putInt("readRecordSort", value)
        }
    private val searchView: SearchView by lazy {
        binding.titleBar.findViewById(R.id.search_view)
    }

    override val binding by viewBinding(ActivityReadRecordBinding::inflate)

    override fun onActivityCreated(savedInstanceState: Bundle?) {
        initView()
    }

    override fun onResume() {
        super.onResume()
        initData()
    }

    override fun onCompatCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.book_read_record, menu)
        syncMenuState(menu)
        return super.onCompatCreateOptionsMenu(menu)
    }

    override fun onPrepareOptionsMenu(menu: Menu): Boolean {
        syncMenuState(menu)
        return super.onPrepareOptionsMenu(menu)
    }

    override fun onMenuOpened(featureId: Int, menu: Menu): Boolean {
        syncMenuState(menu)
        return super.onMenuOpened(featureId, menu)
    }

    private fun syncMenuState(menu: Menu) {
        menu.findItem(R.id.menu_enable_record)?.isChecked = AppConfig.enableReadRecord
        menu.findItem(R.id.menu_simple_layout)?.isChecked = AppConfig.readRecordSimpleLayout
        menu.findItem(R.id.menu_use_days)?.isChecked = AppConfig.readRecordUseDays
        menu.findItem(R.id.menu_show_seconds)?.isChecked = AppConfig.readRecordShowSeconds
        menu.findItem(R.id.menu_fixed_card)?.isChecked = AppConfig.readRecordFixedCard
        when (sortMode) {
            READ_RECORD_SORT_DURATION -> menu.findItem(R.id.menu_sort_read_long)?.isChecked = true
            READ_RECORD_SORT_LAST_READ -> menu.findItem(R.id.menu_sort_read_time)?.isChecked = true
            else -> menu.findItem(R.id.menu_sort_name)?.isChecked = true
        }
    }

    override fun onCompatOptionsItemSelected(item: MenuItem): Boolean {
        when (item.itemId) {
            R.id.menu_sort_name -> {
                sortMode = READ_RECORD_SORT_NAME
                item.isChecked = true
                initData()
            }

            R.id.menu_sort_read_long -> {
                sortMode = READ_RECORD_SORT_DURATION
                item.isChecked = true
                initData()
            }

            R.id.menu_sort_read_time -> {
                sortMode = READ_RECORD_SORT_LAST_READ
                item.isChecked = true
                initData()
            }

            R.id.menu_enable_record -> {
                AppConfig.enableReadRecord = !item.isChecked
            }

            R.id.menu_simple_layout -> {
                AppConfig.readRecordSimpleLayout = !AppConfig.readRecordSimpleLayout
                if (AppConfig.readRecordFixedCard) initData() else recreate()
            }

            R.id.menu_use_days -> {
                AppConfig.readRecordUseDays = !AppConfig.readRecordUseDays
                initData()
            }

            R.id.menu_show_seconds -> {
                AppConfig.readRecordShowSeconds = !AppConfig.readRecordShowSeconds
                initData()
            }

            R.id.menu_fixed_card -> {
                AppConfig.readRecordFixedCard = !AppConfig.readRecordFixedCard
                recreate()
            }

            R.id.menu_clear_record -> clearRecords()
        }
        return super.onCompatOptionsItemSelected(item)
    }

    private fun initView() {
        val background = backgroundColor
        binding.enhancedSummary.root.setCardBackgroundColor(
            if (ColorUtils.isColorLight(background)) background
            else ColorUtils.blendColors(background, Color.WHITE, 0.08f),
        )
        initSearchView()
        binding.tvBookName.setText(R.string.all_read_time)
        binding.tvRemove.setOnClickListener {
            clearRecords()
        }
        if (!AppConfig.readRecordFixedCard && !AppConfig.readRecordSimpleLayout) {
            (binding.enhancedSummary.root.parent as ViewGroup).removeView(binding.enhancedSummary.root)
            adapter.addHeaderView { binding.enhancedSummary }
        }
        binding.recyclerView.adapter = adapter
        binding.recyclerView.applyNavigationBarPadding()
    }

    private fun initSearchView() {
        searchView.applyTint(primaryTextColor)
        searchView.isSubmitButtonEnabled = true
        searchView.queryHint = getString(R.string.search)
        searchView.setOnQueryTextListener(object : SearchView.OnQueryTextListener {
            override fun onQueryTextSubmit(query: String): Boolean {
                searchView.clearFocus()
                return false
            }

            override fun onQueryTextChange(newText: String?): Boolean {
                initData(newText, debounceMs = 200L)
                return false
            }
        })
    }

    private fun initData(
        searchKey: String? = searchView.query?.toString(),
        debounceMs: Long = 0L,
    ) {
        dataJob?.cancel()
        dataJob = lifecycleScope.launch {
            if (debounceMs > 0L) {
                kotlinx.coroutines.delay(debounceMs)
            }
            val (allRecords, readRecords, books) = withContext(IO) {
                val bookshelf = appDb.bookDao.all.sortedBy { it.durChapterTime }
                    .associateBy { it.name to it.author }
                val all = appDb.readRecordDao.allShow
                val filtered = if (searchKey.isNullOrBlank()) {
                    all
                } else {
                    all.filter { it.bookName.contains(searchKey, ignoreCase = true) }
                }
                val sorted = sortReadRecords(filtered, sortMode)
                Triple(all, sorted, bookshelf)
            }
            booksByIdentity = books
            val simple = AppConfig.readRecordSimpleLayout
            binding.compactSummary.isVisible = simple
            binding.enhancedSummary.root.isVisible = !simple
            binding.tvReadingTime.text = formatDuring(
                allRecords.sumOf { it.readTime }, AppConfig.readRecordUseDays, AppConfig.readRecordShowSeconds,
            )
            binding.tvEmpty.isVisible = readRecords.isEmpty()
            bindSummary(allRecords)
            adapter.setItems(readRecords)
        }
    }

    internal fun onRecordMetadataSaved() = initData()

    private fun bindSummary(records: List<ReadRecordShow>) {
        val count = records.size.toString()
        val label = getString(R.string.read_record_book_count, records.size)
        binding.enhancedSummary.tvBookCount.text = SpannableString(label).apply {
            val start = label.indexOf(count)
            if (start >= 0) {
                setSpan(ForegroundColorSpan(accentColor), start, start + count.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                setSpan(RelativeSizeSpan(1.4f), start, start + count.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }
        binding.enhancedSummary.tvTotalDuration.text = getString(
            R.string.read_record_total_duration,
            formatDuring(records.sumOf { it.readTime }, AppConfig.readRecordUseDays, AppConfig.readRecordShowSeconds),
        )
        val top = records.sortedByDescending { it.readTime }.take(3)
        with(binding.enhancedSummary) {
            listOf(coverFirst, coverSecond, coverThird).forEachIndexed { index, image ->
                val record = top.getOrNull(index)
                image.isVisible = record != null
                if (record != null && !AppConfig.readRecordSimpleLayout) loadCover(image, record)
            }
        }
    }

    private fun loadCover(image: ImageView, record: ReadRecordShow) {
        val placeholder = getCompatDrawable(R.drawable.read_record_cover_placeholder)
        val fallback = getPrefString(if (AppConfig.isNightTheme) PreferKey.readRecordCoverDark else PreferKey.readRecordCover)
        val fallbackRequest = ImageLoader.load(this, fallback)
            .error(placeholder)
            .transform(CenterCrop(), RoundedCorners(4.dpToPx()))
        val book = booksByIdentity[record.bookName to record.author]
        val cover = book?.getDisplayCover()?.takeIf { it.isNotBlank() } ?: record.coverUrl
        var options = RequestOptions().set(
            OkHttpModelLoader.loadOnlyWifiOption, AppConfig.loadCoverOnlyWifi,
        )
        book?.getCoverSourceOrigin()?.let {
            options = options.set(OkHttpModelLoader.sourceOriginOption, it)
        }
        image.contentDescription = record.bookName
        ImageLoader.load(this, cover)
            .apply(options)
            .placeholder(placeholder)
            .error(ImageLoader.load(this, record.coverUrl)
                .apply(options)
                .error(fallbackRequest)
                .transform(CenterCrop(), RoundedCorners(4.dpToPx())))
            .transform(CenterCrop(), RoundedCorners(4.dpToPx()))
            .into(image)
    }

    private fun clearRecords() {
        alert(R.string.delete, R.string.sure_del) {
            yesButton {
                lifecycleScope.launch {
                    withContext(IO) {
                        appDb.readRecordDao.clear()
                        ReadRecordCoverCache.prune()
                    }
                    initData()
                }
            }
            noButton()
        }
    }

    inner class RecordAdapter(context: Context) :
        RecyclerAdapter<ReadRecordShow, ItemReadRecordDisplayBinding>(context) {

        private val dateFormat = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())

        override fun getViewBinding(parent: ViewGroup): ItemReadRecordDisplayBinding {
            return ItemReadRecordDisplayBinding.inflate(inflater, parent, false)
        }

        override fun convert(
            holder: ItemViewHolder,
            binding: ItemReadRecordDisplayBinding,
            item: ReadRecordShow,
            payloads: MutableList<Any>,
        ) {
            val author = if (item.hasCombinedAuthors) {
                getString(R.string.read_record_legacy_authors, item.displayAuthor)
            } else {
                item.displayAuthor.ifBlank { getString(R.string.read_record_no_author) }
            }
            binding.compact.root.isVisible = AppConfig.readRecordSimpleLayout
            binding.enhanced.root.isVisible = !AppConfig.readRecordSimpleLayout
            binding.compact.apply {
                tvBookName.text = item.bookName
                tvAuthor.isVisible = true
                tvAuthor.text = context.getString(R.string.author_show, author)
                tvReadingTime.text = formatDuring(item.readTime, AppConfig.readRecordUseDays, AppConfig.readRecordShowSeconds)
                if (item.lastRead > 0) {
                    tvLastReadTime.text = dateFormat.format(item.lastRead)
                } else {
                    tvLastReadTime.text = ""
                }
            }
            if (!AppConfig.readRecordSimpleLayout) {
                binding.enhanced.apply {
                    tvBookName.text = item.bookName
                    tvAuthor.text = author
                    val book = booksByIdentity[item.bookName to item.author]
                    val shouldPreferSnapshotTitle =
                        book != null && resolveReadRecordRestoreTarget(book, item) != null
                    tvChapter.text = if (shouldPreferSnapshotTitle) {
                        item.lastChapterTitle?.takeIf { it.isNotBlank() }
                            ?: book.durChapterTitle?.takeIf { it.isNotBlank() }
                            ?: getString(R.string.read_record_no_chapter)
                    } else {
                        book?.durChapterTitle?.takeIf { it.isNotBlank() }
                            ?: item.lastChapterTitle?.takeIf { it.isNotBlank() }
                            ?: getString(R.string.read_record_no_chapter)
                    }
                    tvReadingTime.text = formatDuring(item.readTime, AppConfig.readRecordUseDays, AppConfig.readRecordShowSeconds)
                    tvLastReadTime.text = if (item.lastRead > 0) dateFormat.format(item.lastRead) else ""
                    loadCover(ivCover, item)
                }
            }
        }

        override fun registerListener(holder: ItemViewHolder, binding: ItemReadRecordDisplayBinding) {
            binding.apply {
                root.setOnLongClickListener {
                    val item = getItemByLayoutPosition(holder.bindingAdapterPosition) ?: return@setOnLongClickListener false
                    showDialogFragment(ReadRecordEditDialog().apply {
                        arguments = Bundle().apply {
                            putString("bookName", item.bookName)
                            putString("author", item.author)
                        }
                    })
                    true
                }
                root.setOnClickListener {
                    val item = getItemByLayoutPosition(holder.bindingAdapterPosition) ?: return@setOnClickListener
                    lifecycleScope.launch {
                        val launchTarget = withContext(IO) {
                            val physicalRecords =
                                appDb.readRecordDao.getRecords(item.bookName, item.author)
                            val candidateNames = readRecordCandidateNames(item, physicalRecords)
                            val existingBook = if (candidateNames.isEmpty()) {
                                null
                            } else {
                                findBookForReadRecord(
                                    item = item,
                                    physicalRecords = physicalRecords,
                                    candidates = appDb.bookDao.findByName(*candidateNames.toTypedArray()),
                                )
                            }
                            if (existingBook != null) {
                                val restoreTarget =
                                    resolveReadRecordRestoreTarget(existingBook, item)
                                if (restoreTarget != null) {
                                    val chapters =
                                        appDb.bookChapterDao.getChapterList(existingBook.bookUrl)
                                    val (resolvedIndex, resolvedPos) =
                                        resolveChapterPositionFromReadRecord(restoreTarget, chapters)
                                    existingBook.durChapterIndex = resolvedIndex
                                    existingBook.durChapterPos = resolvedPos
                                    existingBook.durChapterTitle =
                                        chapters.getOrNull(resolvedIndex)?.title
                                            ?.takeIf { it.isNotBlank() }
                                            ?: restoreTarget.chapterTitle?.takeIf { it.isNotBlank() }
                                            ?: existingBook.durChapterTitle
                                    existingBook.update()
                                    existingBook to ReadRecordRestoreTarget(
                                        chapterIndex = resolvedIndex,
                                        chapterPos = resolvedPos,
                                        chapterTitle = restoreTarget.chapterTitle,
                                    )
                                } else {
                                    existingBook to null
                                }
                            } else {
                                val searchBook = resolveSearchBookIdentityCandidates(item, physicalRecords)
                                    .asSequence()
                                    .mapNotNull { (name, author) ->
                                        if (author.isNotBlank()) {
                                            appDb.searchBookDao.getFirstByNameAuthor(name, author)
                                        } else {
                                            appDb.searchBookDao.getFirstByName(name)
                                        }
                                    }
                                    .firstOrNull()
                                if (searchBook != null) {
                                    val snapshotTarget =
                                        if (item.lastChapterIndex >= 0 || !item.lastChapterTitle.isNullOrBlank()) {
                                            ReadRecordRestoreTarget(
                                                chapterIndex = item.lastChapterIndex.coerceAtLeast(0),
                                                chapterPos = item.lastChapterPos.coerceAtLeast(0),
                                                chapterTitle = item.lastChapterTitle,
                                            )
                                        } else {
                                            null
                                        }
                                    val tempBook = searchBook.toBook().apply {
                                        addType(BookType.notShelf)
                                        snapshotTarget?.let { target ->
                                            durChapterIndex = target.chapterIndex
                                            durChapterPos = target.chapterPos
                                            target.chapterTitle?.takeIf { it.isNotBlank() }?.let { title ->
                                                durChapterTitle = title
                                            }
                                        }
                                    }
                                    val resolvedTempBook = if (appDb.bookDao.insertIgnore(tempBook) == -1L) {
                                        appDb.bookDao.getBook(tempBook.bookUrl) ?: tempBook
                                    } else {
                                        tempBook
                                    }
                                    resolvedTempBook to snapshotTarget
                                } else {
                                    null
                                }
                            }
                        }
                        if (launchTarget == null) {
                            SearchActivity.start(this@ReadRecordActivity, item.bookName)
                        } else {
                            val (targetBook, restoreTarget) = launchTarget
                            startActivityForBook(targetBook) {
                                putExtra("inBookshelf", !targetBook.isNotShelf)
                                if (restoreTarget != null) {
                                    putExtra("chapterChanged", true)
                                    putExtra(EXTRA_FROM_READ_RECORD, true)
                                    putExtra("index", restoreTarget.chapterIndex)
                                    putExtra("chapterPos", restoreTarget.chapterPos)
                                    restoreTarget.chapterTitle?.takeIf { it.isNotBlank() }?.let { title ->
                                        putExtra(EXTRA_READ_RECORD_CHAPTER_TITLE, title)
                                    }
                                }
                            }
                        }
                    }
                }
                compact.tvRemove.setOnClickListener {
                    getItemByLayoutPosition(holder.layoutPosition)?.let { item ->
                        sureDelAlert(item)
                    }
                }
                enhanced.ivRemove.setOnClickListener {
                    getItemByLayoutPosition(holder.layoutPosition)?.let { item ->
                        sureDelAlert(item)
                    }
                }
            }
        }

        private fun sureDelAlert(item: ReadRecordShow) {
            alert(R.string.delete) {
                val author = item.displayAuthor.ifBlank { getString(R.string.read_record_no_author) }
                setMessage(getString(R.string.sure_del_any, "${item.bookName} · $author"))
                yesButton {
                    lifecycleScope.launch {
                        withContext(IO) {
                            appDb.readRecordDao.deleteByBook(item.bookName, item.author)
                            ReadRecordCoverCache.prune()
                        }
                        initData()
                    }
                }
                noButton()
                if (item.hasCombinedAuthors && ReadRecordAuthors.decode(item.author).size > 1) {
                    neutralButton(R.string.read_record_remove_author) { removeAuthorAlert(item) }
                }
            }
        }

        private fun removeAuthorAlert(item: ReadRecordShow) {
            val authors = ReadRecordAuthors.decode(item.author).toList()
            alert(R.string.read_record_remove_author) {
                items(authors) { _, index ->
                    val removedAuthor = authors[index]
                    alert(R.string.read_record_remove_author) {
                        setMessage(getString(R.string.read_record_remove_author_confirm, removedAuthor))
                        yesButton {
                            lifecycleScope.launch {
                                withContext(IO) {
                                    appDb.readRecordDao.removeLegacyAuthor(item.bookName, item.author, removedAuthor)
                                    ReadRecordCoverCache.prune()
                                }
                                initData()
                            }
                        }
                        noButton()
                    }
                }
                noButton()
            }
        }

    }

}
