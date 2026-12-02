package com.narra.browser

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener

/**
 * YouTube の動画データを、一定の大きさ(chunk)ずつ区切って取る。
 * 1本の長い要求で取り続けると、YouTube に速度を絞られて途中で止まることがある。NewPipe や yt-dlp も、同じ理由で区切って取っている。
 * データ全体の大きさは、URL の clen(または当アプリが付けた #cl=)で分かるものだけ区切る。分からないものはそのまま取る。
 */
@UnstableApi
class ChunkedDataSource(private val upstreamFactory: DataSource.Factory, private val chunk: Long) : DataSource {
    private var upstream: DataSource? = null
    private var spec: DataSpec? = null
    private val listeners = ArrayList<TransferListener>()
    private var chunking = false
    private var pos = 0L
    private var end = -1L
    private var chunkEnd = 0L

    override fun addTransferListener(transferListener: TransferListener) {
        listeners.add(transferListener)
        upstream?.addTransferListener(transferListener)
    }

    private fun newUpstream(): DataSource {
        val u = upstreamFactory.createDataSource()
        for (l in listeners) u.addTransferListener(l)
        return u
    }

    private fun lengthOf(uri: Uri): Long {
        uri.getQueryParameter("clen")?.toLongOrNull()?.let { return it }
        val frag = uri.fragment ?: return -1L
        return if (frag.startsWith("cl=")) frag.substring(3).toLongOrNull() ?: -1L else -1L
    }

    override fun open(dataSpec: DataSpec): Long {
        val total = lengthOf(dataSpec.uri)
        val clean = dataSpec.buildUpon().setUri(dataSpec.uri.buildUpon().fragment(null).build()).build()
        spec = clean
        pos = clean.position
        end = if (clean.length != C.LENGTH_UNSET.toLong()) clean.position + clean.length else total
        chunking = clean.uri.path?.startsWith("/videoplayback") == true && end > 0 && end > pos
        if (!chunking) {
            val u = newUpstream()
            upstream = u
            return u.open(clean)
        }
        chunkEnd = pos
        openChunk()
        return end - pos
    }

    private fun openChunk() {
        val len = minOf(chunk, end - pos)
        val s = spec!!.buildUpon().setPosition(pos).setLength(len).build()
        upstream?.close()
        val u = newUpstream()
        upstream = u
        u.open(s)
        chunkEnd = pos + len
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (!chunking) return upstream!!.read(buffer, offset, length)
        var retries = 0
        while (true) {
            if (pos >= end) return C.RESULT_END_OF_INPUT
            if (pos >= chunkEnd) openChunk()
            val want = minOf(length.toLong(), chunkEnd - pos).toInt()
            val n = upstream!!.read(buffer, offset, want)
            if (n == C.RESULT_END_OF_INPUT) {
                // 想定より早く終わった: 続きから取り直す(何度も空振りするなら、終わりとみなす)
                if (pos < chunkEnd && retries++ < 2) { chunkEnd = pos; continue }
                return C.RESULT_END_OF_INPUT
            }
            if (n > 0) pos += n
            return n
        }
    }

    override fun getUri(): Uri? = upstream?.uri

    override fun getResponseHeaders(): Map<String, List<String>> = upstream?.responseHeaders ?: emptyMap()

    override fun close() {
        try { upstream?.close() } finally { upstream = null }
    }
}
