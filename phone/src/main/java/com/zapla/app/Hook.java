package com.zapla.app;

/**
 * Sayfadaki TÜM çerçevelere (gömülü oynatıcılar dahil) sayfa yüklenmeden eklenen dinleyici.
 * Adresinden anlaşılmayan videoları İÇERİĞİNDEN tanır:
 *  - fetch / XMLHttpRequest yanıtları (#EXTM3U = HLS, <MPD = DASH)
 *  - blob: adresiyle yüklenen (sayfada çözülmüş) listeler
 *  - <video>.src, <source>, setAttribute('src') ve oynatma başladığında currentSrc
 *  - <track> altyazıları ve JW Player altyazı listesi (dil ve etiketleriyle)
 * Bulduklarını "zapla" kanalıyla uygulamaya bildirir.
 */
final class Hook {
    static final String SCRIPT = "(function(){if(window.__egHook)return;window.__egHook=1;"
            + "var send=function(type,url,text){try{zapla.postMessage(JSON.stringify({type:type,url:String(url||''),text:text||'',frame:location.href}));}catch(e){}};"
            + "var isList=function(t){return typeof t==='string'&&t.replace(/^\\uFEFF/,'').trimStart().indexOf('#EXTM3U')===0;};"
            + "var isMpd=function(t){return typeof t==='string'&&/^\\s*(<\\?xml[^>]*>\\s*)?<MPD[\\s>]/.test(t.replace(/^\\uFEFF/,'').slice(0,600));};"
            + "var keep=function(t){return t.length<400000?t:'';};"
            + "var abs=function(u){try{return new URL(u,location.href).href;}catch(e){return '';}};"
            + "var check=function(u,t){if(isList(t))send('list',u,keep(t));else if(isMpd(t))send('dash',u,'');};"
            // fetch
            + "var of=window.fetch;if(of){window.fetch=function(){var p=of.apply(this,arguments);try{p.then(function(r){try{"
            + "var ct=(r.headers.get('content-type')||'').toLowerCase(),len=+(r.headers.get('content-length')||0);"
            + "if(ct.indexOf('mpegurl')>=0){r.clone().text().then(function(t){send('list',r.url,keep(t));});return;}"
            + "if(ct.indexOf('dash+xml')>=0){send('dash',r.url,'');return;}"
            // parçalar (.ts/.m4s) ve büyük yanıtlar okunmaz; liste gizlemek için octet-stream/image türü kullanılabilir, onlar okunur
            + "if(/^(video|audio|font)\\/|css|javascript|html|mp2t/.test(ct)||len>2000000||(!len&&/\\.(ts|m4s|mp4|aac)(\\?|$)/i.test(r.url)))return;"
            + "r.clone().text().then(function(t){check(r.url,t);}).catch(function(){});"
            + "}catch(e){}});}catch(e){}return p;};}"
            // XMLHttpRequest
            + "var X=XMLHttpRequest.prototype,oo=X.open,os=X.send;"
            + "X.open=function(m,u){this.__egU=u;return oo.apply(this,arguments);};"
            + "X.send=function(){var x=this;x.addEventListener('load',function(){try{"
            + "if(x.responseType===''||x.responseType==='text'){check(x.responseURL||x.__egU,x.responseText);}"
            + "else if(x.responseType==='document'&&x.responseXML&&x.responseXML.documentElement&&x.responseXML.documentElement.nodeName==='MPD'){send('dash',x.responseURL||x.__egU,'');}"
            + "}catch(e){}});return os.apply(this,arguments);};"
            // blob: (sayfada çözülen listeler)
            + "var oc=URL.createObjectURL;URL.createObjectURL=function(o){var u=oc.apply(this,arguments);try{"
            + "if(o&&o.size!==undefined&&o.size<3000000&&!/^(video|audio|image)\\//.test(o.type||'')&&o.text){o.text().then(function(t){if(isList(t))send('blob',u,t);});}"
            + "}catch(e){}return u;};"
            // <video>.src = 'https://...mp4'
            + "var media=function(v){try{if(v&&/^https?:/i.test(v))send('media',abs(v),'');}catch(e){}};"
            + "try{var d=Object.getOwnPropertyDescriptor(HTMLMediaElement.prototype,'src');if(d&&d.set){Object.defineProperty(HTMLMediaElement.prototype,'src',{get:d.get,configurable:true,"
            + "set:function(v){media(v);return d.set.call(this,v);}});}}catch(e){}"
            // setAttribute('src') ile verilen video/source
            + "try{var sa=Element.prototype.setAttribute;Element.prototype.setAttribute=function(n,v){try{"
            + "if(String(n).toLowerCase()==='src'&&/^(VIDEO|AUDIO|SOURCE)$/.test(this.tagName))media(v);"
            + "if(String(n).toLowerCase()==='src'&&this.tagName==='TRACK')sub(this,v);"
            + "}catch(e){}return sa.apply(this,arguments);};}catch(e){}"
            // altyazılar
            + "var sub=function(el,src){try{var u=abs(src||el.src||el.getAttribute('src'));if(!/^https?:/i.test(u))return;"
            + "send('sub',u,JSON.stringify({lang:el.srclang||el.getAttribute('srclang')||'',label:el.label||el.getAttribute('label')||''}));}catch(e){}};"
            + "var scan=function(){try{"
            + "document.querySelectorAll('video,audio').forEach(function(v){if(v.currentSrc)media(v.currentSrc);"
            + "v.querySelectorAll('source').forEach(function(s){media(s.src);});v.querySelectorAll('track').forEach(function(t){sub(t);});});"
            + "if(window.jwplayer){var j=window.jwplayer();var it=j&&j.getPlaylistItem&&j.getPlaylistItem();"
            + "if(it){if(it.file)media(it.file);(it.sources||[]).forEach(function(s){if(s.file){var f=abs(s.file);if(/m3u8/i.test(f))send('list',f,'');else media(f);}});"
            + "(it.tracks||it.captions||[]).forEach(function(t){if(t.file&&(t.kind||'captions')!=='thumbnails'){var u=abs(t.file);"
            + "if(/^https?:/i.test(u))send('sub',u,JSON.stringify({lang:t.language||t.srclang||'',label:t.label||''}));}});}}"
            + "}catch(e){}};"
            + "document.addEventListener('play',function(){scan();},true);"
            + "document.addEventListener('loadedmetadata',function(){scan();},true);"
            + "var n=0,iv=setInterval(function(){scan();if(++n>10)clearInterval(iv);},2000);"
            + "})();";
}
