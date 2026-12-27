package com.opus.music.party

import fi.iki.elonen.NanoHTTPD

/**
 * Tiny embedded web server for Party Queue. Guests open the host's URL in
 * any browser — no app install needed — and get a search + queue + voting
 * page that talks to these JSON endpoints.
 *
 * Phase H (1.4.0): guests carry a random token (cookie `og`, mirrored to
 * localStorage and sent as `g=`), so identity survives IP changes; a
 * short party code gates the page (the QR link embeds it); the page
 * gains suggestions, played history, live progress and reactions.
 */
class PartyServer(port: Int, private val session: PartySession) : NanoHTTPD(port) {

    override fun serve(http: IHTTPSession): Response {
        return try {
            val uri = http.uri.trimEnd('/')
            val ip = http.remoteIpAddress ?: "unknown"
            // S1: EVERY /api/* route requires the party code (cookie set
            // by landing, ?c=, or X-Party-Code header). Previously only
            // the landing page was gated.
            if (uri.startsWith("/api/") && !isAuthorized(http)) {
                return newFixedLengthResponse(Response.Status.UNAUTHORIZED, "application/json", "{\"ok\":false,\"reason\":\"code\"}")
            }
            when (uri) {
                "" -> landing(http)
                "/api/state" -> json(stateJson(guestKey(http, ip)))
                "/api/search" -> {
                    val q = http.parameters["q"]?.firstOrNull().orEmpty().take(80)
                    json(searchJson(session.search(q, guestKey(http, ip))))
                }
                "/api/add" -> {
                    val key = guestKey(http, ip)
                    val id = http.parameters["id"]?.firstOrNull().orEmpty()
                    val res = session.addSong(id, key)
                    json("""{"ok":${res == "ok" || res == "voted"},"reason":"$res","remaining":${session.policy.addsRemaining(key)}}""")
                }
                "/api/vote" -> {
                    val key = guestKey(http, ip)
                    val id = http.parameters["id"]?.firstOrNull().orEmpty()
                    val (voted, n) = session.vote(id, key)
                    json("""{"ok":true,"voted":$voted,"votes":$n}""")
                }
                "/api/name" -> {
                    val key = guestKey(http, ip)
                    val name = http.parameters["name"]?.firstOrNull().orEmpty()
                    session.setGuestName(key, name)
                    json("""{"ok":true}""")
                }
                "/api/react" -> {
                    val key = guestKey(http, ip)
                    val kind = http.parameters["kind"]?.firstOrNull().orEmpty()
                    val n = session.react(kind, key)
                    json("""{"ok":true,"kind":"${if (kind == "fire") "fire" else "heart"}","count":$n}""")
                }
                "/api/suggest" -> json(searchJson(session.recommendations()))
                else -> newFixedLengthResponse(Response.Status.NOT_FOUND, "text/plain", "not found")
            }
        } catch (e: Exception) {
            newFixedLengthResponse(Response.Status.INTERNAL_ERROR, "text/plain", "error")
        }
    }

    /**
     * Guest identity: cookie token first, then the `g=` param the page
     * sends (localStorage mirror for browsers that block cookies), then
     * the IP as the last-resort fallback.
     */
    private fun isAuthorized(http: IHTTPSession): Boolean {
        val code = session.partyCode
        if (code.isEmpty()) return false
        if (cookie(http, "opc") == code) return true
        if (http.parameters["c"]?.firstOrNull() == code) return true
        if (http.headers["x-party-code"] == code) return true
        return false
    }
    private fun guestKey(http: IHTTPSession, ip: String): String {
        cookie(http, "og")?.takeIf { it.isNotBlank() }?.let { return it }
        http.parameters["g"]?.firstOrNull()?.takeIf { it.isNotBlank() }?.let { return it }
        return ip
    }

    private fun cookie(http: IHTTPSession, name: String): String? {
        val header = http.headers["cookie"] ?: return null
        for (part in header.split(';')) {
            val kv = part.trim().split("=", limit = 2)
            if (kv.size == 2 && kv[0] == name) return kv[1]
        }
        return null
    }

    /**
     * The landing route is gated by the short party code (a light
     * door-lock for the LAN, not a security boundary): the QR link
     * carries ?c=<code>, which sets a cookie; everyone else gets the
     * code-entry page.
     */
    private fun landing(http: IHTTPSession): Response {
        val code = session.partyCode
        if (code.isEmpty()) return html(PAGE)
        val supplied = http.parameters["c"]?.firstOrNull()
        if (supplied == code) {
            val r = html(PAGE)
            r.addHeader("Set-Cookie", "opc=$code; Path=/; Max-Age=86400")
            return r
        }
        if (cookie(http, "opc") == code) return html(PAGE)
        return html(if (supplied != null) CODE_PAGE_WRONG else CODE_PAGE)
    }

    private fun json(body: String): Response =
        newFixedLengthResponse(Response.Status.OK, "application/json", body)

    private fun html(body: String): Response =
        newFixedLengthResponse(Response.Status.OK, "text/html", body)

    private fun esc(s: String?): String =
        (s ?: "").replace("\\", "\\\\").replace("\"", "\\\"")
            .replace("\n", " ").replace("\r", " ")

    private fun stateJson(key: String): String {
        val np = session.nowPlaying()
        val q = session.queueFor(key)
        val (posMs, durMs) = session.progressMs()
        val sb = StringBuilder()
        sb.append("{")
        sb.append("\"party\":\"${esc(session.partyName)}\",")
        if (np != null) {
            sb.append("\"nowPlaying\":{\"id\":\"${esc(np.id)}\",\"title\":\"${esc(np.title)}\",")
            sb.append("\"artist\":\"${esc(np.artist)}\",")
            sb.append("\"positionSec\":${posMs / 1000},\"durationSec\":${durMs / 1000}},")
        } else {
            sb.append("\"nowPlaying\":null,")
        }
        sb.append("\"queue\":[")
        q.forEachIndexed { i, e ->
            if (i > 0) sb.append(",")
            sb.append("{\"id\":\"${esc(e.id)}\",\"title\":\"${esc(e.title)}\",")
            sb.append("\"artist\":\"${esc(e.artist)}\",\"votes\":${e.votes},")
            sb.append("\"voted\":${e.votedByMe},\"mine\":${e.addedByMe},")
            sb.append("\"by\":\"${esc(e.byName)}\",\"autoDj\":${e.autoDj}}")
        }
        sb.append("],")
        sb.append("\"played\":[")
        session.playedSnapshot().forEachIndexed { i, p ->
            if (i > 0) sb.append(",")
            sb.append("{\"title\":\"${esc(p.title)}\",\"artist\":\"${esc(p.artist)}\",")
            sb.append("\"by\":\"${esc(p.byName)}\"}")
        }
        sb.append("],")
        sb.append("\"reactions\":{\"heart\":${session.reactionCount("heart")},")
        sb.append("\"fire\":${session.reactionCount("fire")}},")
        sb.append("\"addsRemaining\":${session.policy.addsRemaining(key)},")
        sb.append("\"voting\":${session.policy.votingEnabled},")
        sb.append("\"guests\":${session.guestCount()}")
        sb.append("}")
        return sb.toString()
    }

    private fun searchJson(songs: List<com.opus.music.network.Song>): String {
        val sb = StringBuilder("{\"results\":[")
        songs.forEachIndexed { i, s ->
            if (i > 0) sb.append(",")
            sb.append("{\"id\":\"${esc(s.id)}\",\"title\":\"${esc(s.title)}\",")
            sb.append("\"artist\":\"${esc(s.artist)}\",\"album\":\"${esc(s.album)}\"}")
        }
        return sb.append("]}").toString()
    }

    companion object {
        private fun codePage(wrong: Boolean) = """
<!DOCTYPE html><html><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>Outro Party Queue</title>
<style>
body{background:#0d0d12;color:#f2f2f5;font-family:system-ui,sans-serif;margin:0;padding:24px;text-align:center}
h1{font-size:22px} p{color:#9a9aa5}
input{width:180px;background:#1a1a22;border:1px solid #2c2c38;color:#fff;border-radius:10px;
 padding:14px;font-size:22px;text-align:center;letter-spacing:6px}
button{background:#7c5cff;border:0;color:#fff;border-radius:10px;padding:14px 22px;font-size:16px;font-weight:700;margin-left:8px}
.err{color:#ff8a80}
</style></head><body>
<h1>&#127926; Outro Party Queue</h1>
<p>Enter the 4-digit party code shown on the host's screen.</p>
${if (wrong) "<p class=\"err\">That code didn't match — try again.</p>" else ""}
<form method="get" action="/">
<input name="c" inputmode="numeric" autocomplete="one-time-code" maxlength="4" placeholder="••••">
<button type="submit">Join</button>
</form>
</body></html>
"""
        private val CODE_PAGE = codePage(false)
        private val CODE_PAGE_WRONG = codePage(true)

        // NOTE: keep this page self-contained (no external requests).
        private const val PAGE = """
<!DOCTYPE html><html><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>Outro Party Queue</title>
<style>
body{background:#0d0d12;color:#f2f2f5;font-family:system-ui,sans-serif;margin:0;padding:16px}
h1{font-size:20px;margin:4px 0 2px} .sub{color:#9a9aa5;font-size:13px;margin-bottom:14px}
.now{background:#1a1a22;border-radius:12px;padding:12px;margin-bottom:14px}
.now .t{font-weight:700} .now .a{color:#9a9aa5;font-size:13px}
.bar{height:4px;background:#2c2c38;border-radius:2px;margin-top:10px;overflow:hidden}
.bar i{display:block;height:100%;background:#7c5cff;width:0%}
.react{margin-top:10px;display:flex;gap:8px}
.react button{background:#26262f;flex:1}
input{width:100%;box-sizing:border-box;background:#1a1a22;border:1px solid #2c2c38;color:#fff;
 border-radius:10px;padding:12px;font-size:16px;margin-bottom:10px}
.namein{background:#14141b}
.row{display:flex;align-items:center;gap:10px;background:#14141b;border-radius:10px;
 padding:10px 12px;margin-bottom:8px}
.row .meta{flex:1;min-width:0}.row .ti{font-weight:600;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
.row .ar{color:#9a9aa5;font-size:12px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
.row .by{color:#6d6d7a;font-size:11px}
.badge{background:#7c5cff;color:#fff;font-size:10px;font-weight:700;border-radius:6px;padding:2px 6px}
button{background:#7c5cff;border:0;color:#fff;border-radius:8px;padding:9px 14px;font-size:14px;font-weight:700}
button.ghost{background:#26262f} button.voted{background:#2f9e6e}
.sec{font-size:12px;text-transform:uppercase;letter-spacing:1px;color:#9a9aa5;margin:16px 0 8px}
.votes{color:#c9b8ff;font-weight:700;font-size:13px;min-width:44px;text-align:center}
.hint{color:#9a9aa5;font-size:12px;text-align:center;margin-top:18px}
.msg{background:#2f9e6e;color:#fff;border-radius:10px;padding:10px 12px;margin-bottom:10px;display:none}
.played .row{opacity:.45}
</style></head><body>
<h1>&#127926; <span id="party">Outro Party Queue</span></h1>
<div class="sub" id="status">connecting&hellip;</div>
<div class="now" id="now"><div class="t">Nothing playing</div></div>
<div class="msg" id="msg"></div>
<input class="namein" id="gname" type="text" placeholder="Your name (shown with your songs)" maxlength="24" autocomplete="off">
<input id="q" type="search" placeholder="Search songs to add&hellip;" autocomplete="off">
<div id="results"></div>
<div class="sec" id="sugsec" style="display:none">Suggested for this party</div>
<div id="suggest"></div>
<div class="sec">Up next</div>
<div id="queue"></div>
<div class="sec" id="playedsec" style="display:none">Played tonight</div>
<div id="played" class="played"></div>
<div class="hint">You can add <b id="left"></b> more songs. Tap &#128077; to vote a song up.</div>
<script>
const R=(id)=>document.getElementById(id);
let TOK=localStorage.getItem('outro_guest');
if(!TOK){TOK='g'+Math.random().toString(36).slice(2,10)+Date.now().toString(36);localStorage.setItem('outro_guest',TOK);}
try{document.cookie='og='+TOK+'; Path=/; Max-Age=2592000';}catch(e){}
async function api(p){const r=await fetch(p+(p.includes('?')?'&':'?')+'g='+encodeURIComponent(TOK));return r.json();}
function esc(s){return (s||'').replace(/&/g,'&amp;').replace(/</g,'&lt;');}
function showMsg(t){const m=R('msg');m.textContent=t;m.style.display='block';setTimeout(()=>{m.style.display='none';},3500);}
R('gname').value=localStorage.getItem('outro_name')||'';
async function saveName(){
  const n=R('gname').value.trim();
  localStorage.setItem('outro_name',n);
  if(n) await api('/api/name?name='+encodeURIComponent(n));
}
R('gname').addEventListener('change',saveName);
if(R('gname').value) saveName();
async function refresh(){
  try{
    const s=await api('/api/state');
    if(s.party) R('party').textContent=s.party;
    R('status').textContent=s.guests+' guest'+(s.guests==1?'':'s')+' connected';
    if(s.nowPlaying){
      const np=s.nowPlaying;
      const pct=(np.durationSec>0)?Math.min(100,Math.round(100*np.positionSec/np.durationSec)):0;
      R('now').innerHTML='<div class="t">'+esc(np.title)+'</div><div class="a">'+esc(np.artist||'')+'</div>'+
        '<div class="bar"><i style="width:'+pct+'%"></i></div>'+
        '<div class="react"><button data-react="heart">&#10084;&#65039; '+(s.reactions.heart||0)+'</button>'+
        '<button data-react="fire">&#128293; '+(s.reactions.fire||0)+'</button></div>';
      R('now').querySelectorAll('[data-react]').forEach(b=>{b.onclick=()=>react(b.getAttribute('data-react'));});
    } else {
      R('now').innerHTML='<div class="t">Nothing playing</div>';
    }
    R('left').textContent=s.addsRemaining;
    R('queue').innerHTML=s.queue.map(e=>
      '<div class="row"><div class="meta"><div class="ti">'+esc(e.title)+'</div>'+
      '<div class="ar">'+esc(e.artist||'')+'</div>'+
      (e.by?'<div class="by">added by '+esc(e.by)+'</div>':'')+'</div>'+
      (e.autoDj?'<span class="badge">Auto-DJ</span>':'')+
      '<div class="votes">'+(e.votes>0?'&#128077; '+e.votes:'')+'</div>'+
      (s.voting?'<button data-vote="'+e.id+'" class="'+(e.voted?'voted':'ghost')+'">'+(e.voted?'&#10003;':'&#128077;')+'</button>':'')+
      '</div>').join('') || '<div class="hint">Queue is empty — add the first song!</div>';
    R('queue').querySelectorAll('[data-vote]').forEach(b=>{b.onclick=()=>vote(b.getAttribute('data-vote'));});
    if(s.played && s.played.length){
      R('playedsec').style.display='block';
      R('played').innerHTML=s.played.map(p=>
        '<div class="row"><div class="meta"><div class="ti">'+esc(p.title)+'</div>'+
        '<div class="ar">'+esc(p.artist||'')+(p.by?' · added by '+esc(p.by):'')+'</div></div></div>').join('');
    }
  }catch(e){}
}
async function vote(id){await api('/api/vote?id='+encodeURIComponent(id));refresh();}
async function react(kind){await api('/api/react?kind='+kind);refresh();}
async function loadSuggest(){
  try{
    const r=await api('/api/suggest');
    if(r.results && r.results.length){
      R('sugsec').style.display='block';
      R('suggest').innerHTML=r.results.map(s=>
        '<div class="row"><div class="meta"><div class="ti">'+esc(s.title)+'</div>'+
        '<div class="ar">'+esc(s.artist||'')+'</div></div>'+
        '<button data-add="'+s.id+'">Add</button></div>').join('');
      R('suggest').querySelectorAll('[data-add]').forEach(b=>{b.onclick=()=>add(b.getAttribute('data-add'));});
    }
  }catch(e){}
}
let t=null;
R('q').addEventListener('input',e=>{
  clearTimeout(t);
  t=setTimeout(async()=>{
    const qv=e.target.value.trim();
    if(qv.length<2){R('results').innerHTML='';return;}
    const r=await api('/api/search?q='+encodeURIComponent(qv));
    R('results').innerHTML=r.results.map(s=>
      '<div class="row"><div class="meta"><div class="ti">'+esc(s.title)+'</div>'+
      '<div class="ar">'+esc(s.artist||'')+(s.album?' · '+esc(s.album):'')+'</div></div>'+
      '<button data-add="'+s.id+'">Add</button></div>').join('');
    R('results').querySelectorAll('[data-add]').forEach(b=>{b.onclick=()=>add(b.getAttribute('data-add'));});
  },350);
});
async function add(id){
  const r=await api('/api/add?id='+encodeURIComponent(id));
  if(r.ok && r.reason=='voted') showMsg('Already queued — voted it up for you \uD83D\uDC4D');
  else if(r.ok) showMsg('Added to the queue!');
  else if(r.reason=='limit') showMsg('You used all your adds!');
  else showMsg('Could not add ('+r.reason+')');
  R('q').value='';R('results').innerHTML='';refresh();
}
refresh();loadSuggest();setInterval(refresh,3000);setInterval(loadSuggest,45000);
</script></body></html>
"""
    }
}
