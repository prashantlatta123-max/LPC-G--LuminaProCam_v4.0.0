package com.luminapro.cam.gallery

import android.app.AlertDialog
import android.content.ContentUris
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.util.Size
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.exifinterface.media.ExifInterface
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.luminapro.cam.editor.PhotoEditorActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class GalleryActivity : AppCompatActivity() {

    private val scope = CoroutineScope(Dispatchers.Main + Job())
    private val imageUris = mutableListOf<Uri>()
    private lateinit var adapter: PhotoAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.BLACK)
        }

        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(24, 42, 24, 18)
        }
        val btnBack = Button(this).apply {
            text = "Camera"
            setTextColor(Color.WHITE)
            isAllCaps = false
            textSize = 12f
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#24242A"))
                cornerRadius = 40f
            }
            setOnClickListener { finish() }
        }
        val header = TextView(this).apply {
            text = "  Lumina Gallery  •  Tap to Edit / DSLR"
            setTextColor(Color.WHITE)
            textSize = 14f
        }
        topBar.addView(btnBack)
        topBar.addView(header)
        root.addView(topBar)

        val recycler = RecyclerView(this).apply {
            layoutManager = GridLayoutManager(this@GalleryActivity, 3)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        adapter = PhotoAdapter(
            items = imageUris,
            onClick = { uri -> openEditor(uri) },
            onLongClick = { uri -> showPhotoActions(uri) }
        )
        recycler.adapter = adapter
        root.addView(recycler)
        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        loadPhotos()
    }

    private fun openEditor(uri: Uri) {
        val intent = Intent(this, PhotoEditorActivity::class.java).apply {
            putExtra("image_uri", uri)
        }
        startActivity(intent)
    }

    private fun showPhotoActions(uri: Uri) {
        val items = arrayOf("Edit / DSLR Portrait Studio", "Share Photo", "Photo EXIF Info")
        AlertDialog.Builder(this)
            .setTitle("Photo Options")
            .setItems(items) { _, which ->
                when (which) {
                    0 -> openEditor(uri)
                    1 -> {
                        val share = Intent(Intent.ACTION_SEND).apply {
                            type = "image/*"
                            putExtra(Intent.EXTRA_STREAM, uri)
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        startActivity(Intent.createChooser(share, "Share via"))
                    }
                    2 -> showExifInfo(uri)
                }
            }
            .show()
    }

    private fun showExifInfo(uri: Uri) {
        val info = try {
            contentResolver.openInputStream(uri)?.use { stream ->
                val exif = ExifInterface(stream)
                val model = exif.getAttribute(ExifInterface.TAG_MODEL) ?: "Unknown"
                val w = exif.getAttribute(ExifInterface.TAG_IMAGE_WIDTH) ?: "?"
                val h = exif.getAttribute(ExifInterface.TAG_IMAGE_LENGTH) ?: "?"
                val iso = exif.getAttribute(ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY) ?: "Auto"
                val exp = exif.getAttribute(ExifInterface.TAG_EXPOSURE_TIME) ?: "Auto"
                "Device: $model\nResolution: ${w}x${h}\nISO: $iso\nShutter: $exp s"
            } ?: "No EXIF data"
        } catch (_: Exception) {
            "EXIF unavailable"
        }

        AlertDialog.Builder(this)
            .setTitle("EXIF Details")
            .setMessage(info)
            .setPositiveButton("OK", null)
            .show()
    }

    private fun loadPhotos() {
        scope.launch {
            val list = withContext(Dispatchers.IO) {
                val result = mutableListOf<Uri>()
                val projection = arrayOf(MediaStore.Images.Media._ID)
                val sort = "${MediaStore.Images.Media.DATE_ADDED} DESC"
                contentResolver.query(
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                    projection, null, null, sort
                )?.use { cursor ->
                    val idCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
                    var count = 0
                    while (cursor.moveToNext() && count < 180) {
                        val id = cursor.getLong(idCol)
                        result.add(ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id))
                        count++
                    }
                }
                result
            }
            imageUris.clear()
            imageUris.addAll(list)
            adapter.notifyDataSetChanged()
        }
    }

    inner class PhotoAdapter(
        private val items: List<Uri>,
        private val onClick: (Uri) -> Unit,
        private val onLongClick: (Uri) -> Unit
    ) : RecyclerView.Adapter<PhotoAdapter.Holder>() {

        inner class Holder(val img: ImageView) : RecyclerView.ViewHolder(img)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
            val size = parent.resources.displayMetrics.widthPixels / 3
            val iv = ImageView(parent.context).apply {
                layoutParams = ViewGroup.LayoutParams(size, size)
                scaleType = ImageView.ScaleType.CENTER_CROP
                setPadding(3, 3, 3, 3)
                setBackgroundColor(Color.parseColor("#141418"))
            }
            return Holder(iv)
        }

        override fun getItemCount() = items.size

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val uri = items[position]
            holder.img.setImageDrawable(null)
            holder.img.tag = uri
            scope.launch {
                val thumb: Bitmap? = withContext(Dispatchers.IO) {
                    try {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            contentResolver.loadThumbnail(uri, Size(320, 320), null)
                        } else {
                            @Suppress("DEPRECATION")
                            MediaStore.Images.Media.getBitmap(contentResolver, uri)
                        }
                    } catch (_: Exception) {
                        null
                    }
                }
                if (holder.img.tag == uri && thumb != null) {
                    holder.img.setImageBitmap(thumb)
                }
            }
            holder.img.setOnClickListener { onClick(uri) }
            holder.img.setOnLongClickListener {
                onLongClick(uri)
                true
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        scope.cancel()
    }
}
