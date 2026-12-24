package com.lokal.browser.web

import android.annotation.SuppressLint
import android.webkit.WebView
import androidx.webkit.JavaScriptReplyProxy
import androidx.webkit.WebViewCompat
import org.json.JSONObject

/**
 * The video the user is watching on the page: for the small window over other apps (picture in picture) only it must be seen, not the whole
 * page. The script lives in every frame, players are often in one of another site. Main thread only.
 */
class PageVideo(web: WebView, private val onChange: () -> Unit) {
    /** [x]…[height] — where it is, in parts of the page's width and height; null — inside a frame, not known. */
    class Playing(val width: Int, val height: Int, val going: Boolean, val place: FloatArray?)

    /** With sound and big enough; null — nothing to take along. Stays while paused in the small window. */
    var now: Playing? = null
        private set
    private var lead: JavaScriptReplyProxy? = null
    private val frames = LinkedHashSet<JavaScriptReplyProxy>()
    private var small = false

    init { if (PageFiles.isSupported) attach(web) }

    @SuppressLint("RequiresFeature")
    private fun attach(web: WebView) {
        val everywhere = setOf("*")
        val world = WebViewCompat.getExecutionWorld(web, "mybrowser-video")
        WebViewCompat.addWebMessageListener(web, "mybrowserVideo", everywhere, world) { _, message, _, isMain, frame ->
            message.data?.let { onMessage(it, isMain, frame) }
        }
        WebViewCompat.addJavaScriptOnEvent(web, SCRIPT, WebViewCompat.INJECTION_EVENT_DOCUMENT_START, everywhere, world)
    }

    private fun onMessage(text: String, isMain: Boolean, frame: JavaScriptReplyProxy) {
        when (text) {
            "hello" -> {
                if (isMain) {
                    frames.clear()
                    set(null, null)
                }
                frames += frame
                if (small) frame.postMessage("in")
            }
            "none" -> if (frame == lead) set(null, null)
            else -> {
                val o = JSONObject(text)
                val new = Playing(o.optInt("w"), o.optInt("h"), o.optBoolean("on"), if (isMain) FloatArray(4) { o.getJSONArray("at").getDouble(it).toFloat() } else null)
                // Another frame takes over only by playing.
                if (frame == lead || new.going) set(new, frame)
            }
        }
    }

    private fun set(new: Playing?, frame: JavaScriptReplyProxy?) {
        if (new == null && now == null) return
        now = new
        lead = frame
        onChange()
    }

    /** Only the video is left of the page, and back. */
    fun setSmall(on: Boolean) {
        if (small == on) return
        small = on
        frames.forEach { it.postMessage(if (on) "in" else "out") }
    }

    fun toggle() { lead?.postMessage("toggle") }
    fun pause() { lead?.postMessage("pause") }

    private companion object {
        /**
         * The video is put on top of everything as a `popover`: nothing it is inside of can cut or move it then, and unlike the full screen it
         * needs no touch. A frame does it with itself in the page above.
         * The page keeps its size and only its picture is made smaller (ui/VideoWindow `asVideoWindow`): YouTube stops a player smaller than it
         * likes, again and again. What stops right after the change is started again (`calm`).
         */
        const val SCRIPT = """(()=>{
const port=mybrowserVideo,known=new Set(),up=new Map();
let v=null,small=false,last='none',calm=0,stoppedAt=-1e9;
const moved=()=>{calm=performance.now()+1500};
const area=e=>{const r=e.getBoundingClientRect();return r.width*r.height};
const good=e=>e.isConnected&&!e.paused&&!e.ended&&!e.muted&&e.volume>0&&e.videoWidth>0&&area(e)>=20000;
const css=new CSSStyleSheet();
css.replaceSync('[data-mybrowser-video]{position:fixed!important;inset:0 auto auto 0!important;display:block!important;visibility:visible!important;opacity:1!important;width:min(100vw,100vh * var(--mybrowser-shape))!important;height:min(100vh,100vw / var(--mybrowser-shape))!important;min-width:0!important;min-height:0!important;max-width:none!important;max-height:none!important;margin:0!important;padding:0!important;border:0!important;transform:none!important;filter:none!important;object-fit:contain!important;object-position:center!important;background:#000!important;z-index:2147483647!important}');
const raise=(e,shape)=>{
 if(!e||up.has(e))return;
 const root=e.getRootNode();
 if(!root.adoptedStyleSheets.includes(css))root.adoptedStyleSheets=[...root.adoptedStyleSheets,css];
 up.set(e,e.getAttribute('popover'));
 e.style.setProperty('--mybrowser-shape',shape);
 e.setAttribute('data-mybrowser-video','');
 // What is on the full screen is on top already, and as a popover it would vanish.
 if(root.fullscreenElement!==e)try{e.popover='manual';e.showPopover()}catch(x){}
};
const lower=()=>{for(const [e,old] of up){try{e.hidePopover()}catch(x){}e.removeAttribute('data-mybrowser-video');e.style.removeProperty('--mybrowser-shape');if(old===null)e.removeAttribute('popover');else e.setAttribute('popover',old)}up.clear()};
const above=shape=>{if(window!==top)parent.postMessage('mybrowser-video '+shape,'*')};
const tell=()=>{
 const best=[...known].filter(good).sort((a,b)=>area(b)-area(a))[0];
 if(best&&!(small&&v&&v.isConnected))v=best;
 for(const e of known)if(!e.isConnected&&e!==v)known.delete(e);
 let say='none';
 if(v&&v.isConnected&&(good(v)||small)){
  const r=v.getBoundingClientRect();
  say=JSON.stringify({w:v.videoWidth,h:v.videoHeight,on:!v.paused&&!v.ended,at:small?[0,0,1,1]:[r.x/innerWidth,r.y/innerHeight,r.width/innerWidth,r.height/innerHeight].map(n=>+n.toFixed(3))});
 }
 if(say!==last){last=say;port.postMessage(say)}
 if(small&&say!=='none'&&!up.has(v)){const s=v.videoWidth/v.videoHeight;raise(v,s);above(s)}
};
const heard=e=>{const t=e.composedPath()[0];
 if(e.type==='pause'&&t===v&&!v.ended){if(performance.now()<calm){v.play().catch(()=>{});return}stoppedAt=performance.now()}
 if(t instanceof HTMLVideoElement){known.add(t);tell()}};
for(const n of ['playing','play','pause','ended','volumechange','emptied','resize','loadedmetadata'])addEventListener(n,heard,true);
addEventListener('message',e=>{
 const m=small&&typeof e.data==='string'&&/^mybrowser-video ([\d.]+)${'$'}/.exec(e.data);
 if(!m)return;
 const f=[...document.querySelectorAll('iframe')].find(f=>f.contentWindow===e.source);
 if(f){raise(f,+m[1]);above(+m[1])}
});
addEventListener('resize',()=>{if(small)moved()});
setInterval(()=>{if(last!=='none')tell()},1000);
port.onmessage=e=>{
 if(e.data==='in'){small=true;if(v&&!v.paused)moved();else if(v&&performance.now()-stoppedAt<1500){moved();v.play().catch(()=>{})}if(v||last!=='none')tell()}
 else if(e.data==='out'){small=false;if(v&&!v.paused)moved();lower();tell()}
 else if(!v)return;
 else if(e.data==='pause'||!v.paused&&!v.ended){calm=0;v.pause()}
 else v.play().catch(()=>{});
};
port.postMessage('hello')})()"""
    }
}
