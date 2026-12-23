package com.lokal.browser.web

import android.annotation.SuppressLint
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.webkit.WebView
import androidx.webkit.JavaScriptReplyProxy
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import org.json.JSONObject
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * Files made by the page itself (`blob:`): they live in one of its frames, only a script there can read them, so it hands
 * them over in parts. The scripts also tell the names of `<a download="…">`: WebView doesn't. Main thread only, except [Blob.read].
 */
class PageFiles(web: WebView) {
    private val frames = LinkedHashSet<JavaScriptReplyProxy>()
    /** Address → the name given by the page. */
    private val names = object : LinkedHashMap<String, String>() {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>) = size > 50
    }
    private val asked = HashMap<String, (JavaScriptReplyProxy, String) -> Unit>()
    private val open = HashMap<String, Blob>()
    private var nextId = 0

    fun nameOf(url: String): String? = names[url]

    init { if (isSupported) attach(web) }

    @SuppressLint("RequiresFeature")
    private fun attach(web: WebView) {
        val everywhere = setOf("*")
        val world = WebViewCompat.getExecutionWorld(web, WORLD)
        val page = WebViewCompat.getExecutionWorld(web, androidx.webkit.JavaScriptExecutionWorld.PAGE_WORLD_NAME)
        WebViewCompat.addWebMessageListener(web, PORT, everywhere, world) { _, message, _, isMain, frame ->
            message.data?.let { onMessage(it, isMain, frame) }
        }
        WebViewCompat.addJavaScriptOnEvent(web, READER, WebViewCompat.INJECTION_EVENT_DOCUMENT_START, everywhere, world)
        WebViewCompat.addJavaScriptOnEvent(web, WATCHER, WebViewCompat.INJECTION_EVENT_DOCUMENT_START, everywhere, page)
    }

    /** `what \n id-or-address \n the rest` */
    private fun onMessage(text: String, isMain: Boolean, frame: JavaScriptReplyProxy) {
        val (what, id, rest) = text.split('\n', limit = 3).let { Triple(it[0], it.getOrElse(1) { "" }, it.getOrElse(2) { "" }) }
        when (what) {
            "hello" -> {
                if (isMain) frames.clear() // another document, its frames are gone
                frames += frame
            }
            "name" -> names[id] = rest
            "found" -> asked[id]?.invoke(frame, rest)
            "part" -> open[id]?.parts?.put(Base64.decode(rest, Base64.DEFAULT))
            "lost" -> open[id]?.parts?.put(LOST)
        }
    }

    /** Looks for the blob in every frame; null — none has it. */
    fun find(url: String, done: (Blob?) -> Unit) {
        val id = "${++nextId}"
        if (frames.isEmpty()) return done(null)
        var left = frames.size
        asked[id] = { frame, rest ->
            if (rest.isNotEmpty()) {
                asked.remove(id)
                val (size, mime) = rest.split('\n', limit = 2)
                done(Blob(id, frame, size.toLong(), mime).also { open[id] = it })
            } else if (--left == 0) {
                // No frame has it.
                asked.remove(id)
                done(null)
            }
        }
        for (frame in frames.toList()) frame.send("open", id, url)
        main.postDelayed({ if (asked.remove(id) != null) done(null) }, FIND_MS)
    }

    /** The page is going away: whoever reads from it must not wait. */
    fun close() {
        open.values.forEach { it.parts.put(LOST) }
        open.clear()
    }

    inner class Blob(private val id: String, private val frame: JavaScriptReplyProxy, val size: Long, val mime: String) {
        internal val parts = LinkedBlockingQueue<ByteArray>()

        /** The part from [from], on a background thread; null — the page is gone. */
        fun read(from: Long): ByteArray? {
            main.post { frame.send("read", id, from) }
            return parts.poll(READ_MS, TimeUnit.MILLISECONDS)?.takeIf { it !== LOST }
        }

        fun close() {
            main.post {
                open.remove(id)
                frame.send("close", id, "")
            }
        }
    }

    private fun JavaScriptReplyProxy.send(what: String, id: String, value: Any) =
        postMessage(JSONObject().put("what", what).put("id", id).put("value", value).toString())

    companion object {
        private const val WORLD = "mybrowser-files"
        private const val PORT = "mybrowserFiles"
        private const val FIND_MS = 5_000L
        private const val READ_MS = 30_000L
        private val LOST = ByteArray(0)
        private val main = Handler(Looper.getMainLooper())

        val isSupported: Boolean by lazy {
            WebViewFeature.isFeatureSupported(WebViewFeature.JS_INJECTION_IN_FRAME_AND_WORLD) && WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)
        }

        /**
         * In the page's own world. Sites forget a blob right after the click, before we can read it — so a bit later;
         * the link itself is often never put into the page, so its click is seen only here. Proxies look native to the page.
         * A strict CSP forbids even our script to read the address, then the blob itself is handed over inside a file field:
         * elements are the only thing both worlds see.
         */
        private const val WATCHER = """(()=>{
const tell=a=>{try{if(a instanceof HTMLAnchorElement&&a.hasAttribute('download'))document.dispatchEvent(new CustomEvent('mybrowser-file',{detail:a.href+'\n'+a.download}))}catch(e){}};
const wrap=(o,k,f)=>{const native=o[k];o[k]=new Proxy(native,{apply(t,self,args){return f(t,self,args)}})};
const blobs=new Map();
wrap(URL,'createObjectURL',(t,self,args)=>{const u=Reflect.apply(t,self,args);if(args[0] instanceof Blob)blobs.set(u,args[0]);return u});
document.addEventListener('mybrowser-file-get',e=>{const b=blobs.get(e.detail);if(!b)return;
 const d=new DataTransfer(),i=document.createElement('input');d.items.add(new File([b],'file',{type:b.type}));i.type='file';i.files=d.files;
 document.dispatchEvent(new MouseEvent('mybrowser-file-take',{relatedTarget:i}))});
wrap(URL,'revokeObjectURL',(t,self,args)=>{setTimeout(()=>{blobs.delete(args[0]);try{Reflect.apply(t,self,args)}catch(e){}},15000)});
wrap(HTMLElement.prototype,'click',(t,self,args)=>{tell(self);return Reflect.apply(t,self,args)});
wrap(EventTarget.prototype,'dispatchEvent',(t,self,args)=>{if(args[0]&&args[0].type==='click')tell(self);return Reflect.apply(t,self,args)});
addEventListener('click',e=>{tell(e.composedPath().find(x=>x instanceof HTMLAnchorElement))},true);
})()"""

        /** In our own world: the page doesn't see it. */
        private const val READER = """(()=>{
const blobs=new Map(),say=(...a)=>mybrowserFiles.postMessage(a.join('\n'));
document.addEventListener('mybrowser-file',e=>{const [u,...n]=String(e.detail).split('\n');say('name',u,n.join(' '))});
mybrowserFiles.onmessage=async e=>{
 const m=JSON.parse(e.data);
 if(m.what==='open'){let b;try{b=await(await fetch(m.value)).blob()}catch(x){
  const take=e=>{b=e.relatedTarget&&e.relatedTarget.files[0]};
  document.addEventListener('mybrowser-file-take',take);
  document.dispatchEvent(new CustomEvent('mybrowser-file-get',{detail:m.value}));
  document.removeEventListener('mybrowser-file-take',take)}
  if(b){blobs.set(m.id,b);say('found',m.id,b.size,b.type)}else say('found',m.id)}
 else if(m.what==='read'){const b=blobs.get(m.id);if(!b)return say('lost',m.id);
  const r=new FileReader();r.onload=()=>say('part',m.id,r.result.slice(r.result.indexOf(',')+1));r.onerror=()=>say('lost',m.id);r.readAsDataURL(b.slice(m.value,m.value+1048576))}
 else blobs.delete(m.id);
};
say('hello')})()"""
    }
}
