package com.example.btproject2.ui.dialogs

import android.app.Dialog
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.fragment.app.DialogFragment
import com.example.btproject2.R
import com.example.btproject2.models.MomentPhoto
import com.example.btproject2.utils.MomentPhotoStorageHelper
import java.util.concurrent.Executors

/**
 * Full-screen photo lightbox for viewing 1-3 compressed Family Moment photos cleanly.
 */
class MomentLightboxDialog : DialogFragment() {

    private var photos: List<MomentPhoto> = emptyList()
    private var startIndex: Int = 0
    private var metaTitle: String = ""
    private var captionText: String = ""

    private val ioExecutor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    companion object {
        const val TAG = "MomentLightboxDialog"

        fun newInstance(
            photos: List<MomentPhoto>,
            startIndex: Int,
            metaTitle: String,
            captionText: String
        ): MomentLightboxDialog {
            return MomentLightboxDialog().apply {
                this.photos = photos
                this.startIndex = startIndex.coerceIn(0, (photos.size - 1).coerceAtLeast(0))
                this.metaTitle = metaTitle
                this.captionText = captionText
            }
        }
    }

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val dialog = super.onCreateDialog(savedInstanceState)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        return dialog
    }

    override fun onStart() {
        super.onStart()
        dialog?.window?.setLayout(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        )
        dialog?.window?.setBackgroundDrawableResource(android.R.color.transparent)
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? {
        return inflater.inflate(R.layout.dialog_moment_lightbox, container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        if (photos.isEmpty()) {
            dismiss()
            return
        }

        val tvMeta = view.findViewById<TextView>(R.id.tvLightboxMeta)
        val btnClose = view.findViewById<TextView>(R.id.btnLightboxClose)
        val ivPhoto = view.findViewById<ImageView>(R.id.ivLightboxPhoto)
        val layoutPager = view.findViewById<LinearLayout>(R.id.layoutLightboxPager)
        val btnPrev = view.findViewById<TextView>(R.id.btnLightboxPrev)
        val btnNext = view.findViewById<TextView>(R.id.btnLightboxNext)
        val tvCounter = view.findViewById<TextView>(R.id.tvLightboxCounter)
        val tvCaption = view.findViewById<TextView>(R.id.tvLightboxCaption)

        tvMeta.text = metaTitle
        tvCaption.text = captionText
        tvCaption.visibility = if (captionText.isBlank()) View.GONE else View.VISIBLE

        btnClose.setOnClickListener { dismiss() }

        var idx = startIndex

        fun bindIndex() {
            val item = photos.getOrNull(idx) ?: return
            if (photos.size > 1) {
                layoutPager.visibility = View.VISIBLE
                tvCounter.text = "${idx + 1} / ${photos.size}"
            } else {
                layoutPager.visibility = View.GONE
            }

            val cached = MomentPhotoStorageHelper.getMemoryCachedBitmap(item)
            if (cached != null) {
                ivPhoto.setImageBitmap(cached)
            } else {
                ivPhoto.setImageDrawable(null)
                val ctx = context?.applicationContext ?: return
                val expectedId = item.id
                ivPhoto.tag = expectedId
                ioExecutor.execute {
                    val bmp = MomentPhotoStorageHelper.loadBitmap(ctx, item)
                    mainHandler.post {
                        if (isAdded && ivPhoto.tag == expectedId && bmp != null) {
                            ivPhoto.setImageBitmap(bmp)
                        }
                    }
                }
            }
        }

        btnPrev.setOnClickListener {
            idx = if (idx > 0) idx - 1 else photos.size - 1
            bindIndex()
        }
        btnNext.setOnClickListener {
            idx = (idx + 1) % photos.size
            bindIndex()
        }

        bindIndex()
    }

    override fun onDestroy() {
        ioExecutor.shutdownNow()
        super.onDestroy()
    }
}
