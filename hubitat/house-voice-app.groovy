/**
 * House Voice: any text from this hub, spoken on a chosen Echo by your own private Alexa skill.
 *
 * How it works:
 * 1. Each talking Echo has a speaker device here, for example "Living Room Echo Speaker". A rule calls
 *    speak("...") on it. This app keeps the text, and the speaker's contact opens for a few seconds.
 * 2. Hubitat's Amazon Echo Skill app shares the speaker's contact with Alexa. An Alexa routine says:
 *    when "Living Room Echo Speaker" opens, run the skill on Living Room Echo.
 * 3. The skill (a development-stage custom skill in your own free Amazon developer account) sends its
 *    request to this app's address through Hubitat's cloud. This app answers with the waiting text, and
 *    Alexa speaks it.
 *
 * Checks on every request from Alexa: the Hubitat access token in the address; the skill ID must equal the
 * one entered below; the request's time must be within 150 seconds of the hub's clock. Amazon also lists a
 * check of its signature certificate as required. This app does not do that check: Hubitat apps cannot
 * fetch and verify Amazon's certificate chain. That a development skill works without it is tested, not
 * assumed (RECIPE.md, check H1).
 *
 * Which Echo is asking: each speaker is paired with one Echo. Press Pair for the speaker; for the next
 * 5 minutes the first request from an Echo not yet paired is bound to it. After that each Echo hears only
 * its own speaker's messages. A request from an Echo that is not paired hears "This Echo is not paired".
 *
 * The app reads only its own stored text and sends no command to any device.
 */
import groovy.transform.Field

@Field static final int MAX_BODY_CHARS = 65536
@Field static final int MAX_SPOKEN_CHARS = 600
@Field static final long TIMESTAMP_TOLERANCE_MS = 150000L
@Field static final long PAIR_WINDOW_MS = 300000L
@Field static final String DRIVER = 'House Voice Speaker'
@Field static final String NS = 'gordonthelander'

definition(
    name: 'House Voice',
    namespace: 'gordonthelander',
    author: 'Gordon Thelander',
    description: 'Speak any text from this hub on a chosen Echo, through your own private Alexa skill.',
    category: 'Convenience',
    iconUrl: '',
    iconUrl2x: '',
    oauth: true,
    singleInstance: true
)

preferences {
    page(name: 'mainPage')
}

mappings {
    path('/alexa') { action: [POST: 'alexaPost'] }
}

// ---------------------------------------------------------------- page

Map mainPage() {
    dynamicPage(name: 'mainPage', title: 'House Voice', install: true, uninstall: true) {
        section('Address for your Alexa skill') {
            String url = skillAddress()
            if (url == null) {
                paragraph '<b>OAuth is not on for this app.</b> In Apps Code, open House Voice, press OAuth, then Enable OAuth in App, then Update. Then come back here.'
            } else {
                paragraph "Paste this into the skill's Endpoint, Default Region (developer console, Build, Endpoint, HTTPS). Keep it private: anyone with it can read a waiting message, though they cannot command anything."
                paragraph "<textarea readonly rows='3' style='width:100%;font-family:monospace;font-size:12px'>${url}</textarea>"
                input name: 'btnNewToken', type: 'button', title: 'Make a new access token (the old address stops working at once)'
            }
            input name: 'skillId', type: 'text', title: 'Skill ID (the setup script prints it; starts amzn1.ask.skill.)', required: false, submitOnChange: true
            if (!settings.skillId) paragraph '<b>Until the Skill ID is entered, every request from Alexa is refused.</b>'
        }
        section('Speakers (one per Echo that should talk)') {
            List kids = getChildDevices().sort { it.displayName }
            if (kids.isEmpty()) paragraph 'No speakers yet.'
            kids.each { d ->
                String dni = d.deviceNetworkId
                String bound = bindings()[dni]
                Long until = (pairWindows()[dni] ?: 0L) as Long
                String pairing = until > now() ? " - <b>pairing open for ${Math.round((until - now()) / 1000)} s</b>: start the skill on that Echo now" : ''
                String paired = bound ? "paired with Echo ...${tail(bound)}" : 'not paired'
                Map last = (timings()[dni] ?: [:]) as Map
                String timing = last.gapMs != null ? "; last open to Alexa's request: ${last.gapMs} ms" : ''
                paragraph "<b>${d.displayName}</b>: ${paired}${pairing}${timing}"
                input name: "btnPair_${d.id}", type: 'button', title: "Pair ${d.displayName}"
                if (bound) input name: "btnUnpair_${d.id}", type: 'button', title: "Unpair ${d.displayName}"
                input name: "btnTest_${d.id}", type: 'button', title: "Speak the test line on ${d.displayName}"
                input name: "btnRemove_${d.id}", type: 'button', title: "Remove ${d.displayName}"
            }
            input name: 'newSpeakerName', type: 'text', title: 'New speaker name, for example Living Room Echo Speaker', required: false
            input name: 'btnAdd', type: 'button', title: 'Add speaker'
        }
        section('Options') {
            input name: 'testLine', type: 'text', title: 'Test line', defaultValue: 'This is House Voice.', required: false
            input name: 'maxAgeSeconds', type: 'number', title: 'A message older than this many seconds is not spoken', defaultValue: 60, range: '10..600', required: false
            input name: 'sayNothing', type: 'bool', title: "Say \"Nothing to say\" when no message is waiting (off: stay silent)", defaultValue: true
            input name: 'logInfo', type: 'bool', title: 'Log each request', defaultValue: true
        }
    }
}

void appButtonHandler(String btn) {
    if (btn == 'btnNewToken') {
        try { revokeAccessToken() } catch (Exception e) { }
        state.accessToken = null
        ensureToken()
        log.info 'House Voice: new access token made; paste the new address into the skill.'
        return
    }
    if (btn == 'btnAdd') {
        String name = (settings.newSpeakerName ?: '').trim()
        if (!name) { log.warn 'House Voice: type a speaker name first.'; return }
        String dni = "house-voice-${now()}"
        addChildDevice(NS, DRIVER, dni, [name: name, label: name, isComponent: false])
        app.removeSetting('newSpeakerName')
        log.info "House Voice: added ${name}"
        return
    }
    def m = btn =~ /^btn(Pair|Unpair|Test|Remove)_(\d+)$/
    if (!m.matches()) return
    String what = m[0][1]
    def d = getChildDevices().find { it.id.toString() == m[0][2] }
    if (d == null) return
    String dni = d.deviceNetworkId
    switch (what) {
        case 'Pair':
            Map w = pairWindows(); w[dni] = now() + PAIR_WINDOW_MS; atomicState.pairWindows = w
            log.info "House Voice: pairing open for ${d.displayName} for 5 minutes"
            break
        case 'Unpair':
            Map b = bindings(); b.remove(dni); atomicState.bindings = b
            d.sendEvent(name: 'pairedEcho', value: 'not paired')
            log.info "House Voice: ${d.displayName} unpaired"
            break
        case 'Test':
            d.speak((settings.testLine ?: 'This is House Voice.') as String)
            break
        case 'Remove':
            forget(dni)
            deleteChildDevice(dni)
            break
    }
}

// ---------------------------------------------------------------- lifecycle

void installed() { ensureToken() }

void updated() { ensureToken() }

void uninstalled() {
    getChildDevices().each { deleteChildDevice(it.deviceNetworkId) }
}

private void ensureToken() {
    if (state.accessToken) return
    try { createAccessToken() } catch (Exception e) { log.warn 'House Voice: OAuth is not on for this app in Apps Code.' }
}

private String skillAddress() {
    ensureToken()
    if (!state.accessToken) return null
    return "${getFullApiServerUrl()}/alexa?access_token=${state.accessToken}".toString()
}

// ---------------------------------------------------------------- called by the speakers

/** Keeps the text for this speaker. Returns false, and keeps nothing, when the text is empty. */
boolean houseVoiceKeep(def d, String text) {
    String t = cleanText(text)
    if (!t) {
        log.warn "House Voice: ${d.displayName} was asked to speak empty text; nothing kept."
        return false
    }
    Map msgs = messages()
    msgs[d.deviceNetworkId] = [text: t, at: now(), spoken: false]
    atomicState.messages = msgs
    d.sendEvent(name: 'messageStatus', value: 'waiting')
    return true
}

/** The moment the contact opened, for the open-to-request gap shown on this page. */
void houseVoiceOpened(def d) {
    Map t = timings()
    t[d.deviceNetworkId] = [openAt: now(), gapMs: null]
    atomicState.timings = t
}

// ---------------------------------------------------------------- Alexa

def alexaPost() {
    long received = now()
    String raw = bodyText()
    if (raw.length() > MAX_BODY_CHARS) return refuse('too large')
    Map req
    try {
        Object v = new groovy.json.JsonSlurper().parseText(raw)
        if (!(v instanceof Map)) return refuse('not a JSON object')
        req = (Map) v
    } catch (Exception e) {
        return refuse('not JSON')
    }
    String appId = req.context?.System?.application?.applicationId ?: req.session?.application?.applicationId
    if (!settings.skillId || appId != settings.skillId.trim()) return refuse('wrong or missing skill ID')
    Long ts = parseTime(req.request?.timestamp as String)
    if (ts == null || Math.abs(received - ts) > TIMESTAMP_TOLERANCE_MS) return refuse('timestamp outside 150 s')

    String type = req.request?.type as String
    if (type == 'SessionEndedRequest') return answer(null)
    if (type == 'IntentRequest') {
        String intent = req.request?.intent?.name as String
        if (intent in ['AMAZON.StopIntent', 'AMAZON.CancelIntent', 'AMAZON.NavigateHomeIntent']) return answer(null)
        if (intent == 'AMAZON.HelpIntent') return answer('House Voice speaks messages from your Hubitat hub.')
    } else if (type != 'LaunchRequest') {
        return answer(null)
    }

    String echo = req.context?.System?.device?.deviceId as String
    if (!echo) return answer('This request did not say which Echo sent it.')
    String dni = bindings().find { k, v -> v == echo }?.key
    String prefix = ''
    if (dni == null) {
        dni = pairIfOpen(echo)
        if (dni == null) {
            if (settings.logInfo != false) log.info "House Voice: request from Echo ...${tail(echo)}, which is not paired"
            return answer('This Echo is not paired. Open House Voice on your hub and press Pair.')
        }
        prefix = 'Paired. '
    }
    def d = getChildDevice(dni)
    Map t = timings()
    Map tm = (t[dni] ?: [:]) as Map
    if (tm.openAt != null && tm.gapMs == null) {
        tm.gapMs = received - (tm.openAt as Long)
        t[dni] = tm
        atomicState.timings = t
    }
    Map msgs = messages()
    Map m = (msgs[dni] ?: null) as Map
    long maxAge = ((settings.maxAgeSeconds ?: 60) as Long) * 1000L
    String text = null
    if (m != null && m.spoken != true) {
        long age = received - (m.at as Long)
        if (age <= maxAge) {
            text = m.text as String
            m.spoken = true
            msgs[dni] = m
            atomicState.messages = msgs
            d?.sendEvent(name: 'messageStatus', value: 'spoken')
        } else {
            d?.sendEvent(name: 'messageStatus', value: 'expired')
        }
        if (settings.logInfo != false) log.info "House Voice: ${d?.displayName} request at ${received}, message age ${age} ms, open-to-request ${tm.gapMs} ms, ${text != null ? 'spoken' : 'too old'}"
    } else if (settings.logInfo != false) {
        log.info "House Voice: ${d?.displayName} request at ${received}, no message waiting"
    }
    if (text != null) return answer(prefix + text)
    if (prefix) return answer('Paired.')
    return answer(settings.sayNothing == false ? null : 'Nothing to say.')
}

private String pairIfOpen(String echo) {
    Map w = pairWindows()
    List open = w.findAll { k, v -> (v as Long) > now() }.collect { it.key }
    if (open.size() != 1) return null
    String dni = open[0]
    Map b = bindings(); b[dni] = echo; atomicState.bindings = b
    w.remove(dni); atomicState.pairWindows = w
    getChildDevice(dni)?.sendEvent(name: 'pairedEcho', value: "Echo ...${tail(echo)}")
    log.info "House Voice: ${getChildDevice(dni)?.displayName} paired with Echo ...${tail(echo)}"
    return dni
}

/** Alexa's answer. Text is spoken as SSML, already cleaned; null ends the session silently. */
private def answer(String text) {
    Map response = [shouldEndSession: true]
    if (text) response.outputSpeech = [type: 'SSML', ssml: "<speak>${escapeSsml(text)}</speak>".toString()]
    render(status: 200, contentType: 'application/json', headers: ['Cache-Control': 'no-store'],
           data: groovy.json.JsonOutput.toJson([version: '1.0', response: response]))
}

private def refuse(String why) {
    log.warn "House Voice: refused a request (${why})"
    render(status: 400, contentType: 'application/json', headers: ['Cache-Control': 'no-store'],
           data: groovy.json.JsonOutput.toJson([ok: false]))
}

// ---------------------------------------------------------------- helpers

/** Trims, removes control characters, caps the length at a word boundary. Empty stays empty. */
private String cleanText(String s) {
    if (s == null) return ''
    String t = s.replaceAll(/[\u0000-\u001F\u007F]/, ' ').replaceAll(/\s+/, ' ').trim()
    if (t.length() > MAX_SPOKEN_CHARS) {
        int cut = t.lastIndexOf(' ', MAX_SPOKEN_CHARS)
        t = t.substring(0, cut > MAX_SPOKEN_CHARS / 2 ? cut : MAX_SPOKEN_CHARS)
        log.warn "House Voice: text cut to ${t.length()} characters"
    }
    return t
}

private static String escapeSsml(String s) {
    return s.replace('&', '&amp;').replace('<', '&lt;').replace('>', '&gt;')
}

private Long parseTime(String s) {
    if (!s) return null
    try {
        String t = s.replaceFirst(/\.\d+/, '')
        return new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssX").parse(t).getTime()
    } catch (Exception e) {
        return null
    }
}

private String bodyText() {
    Object b = null
    try { b = request?.body } catch (Exception e) { b = null }
    String t = b instanceof byte[] ? new String((byte[]) b, 'UTF-8') : b?.toString()
    return t == null ? '' : t
}

private static String tail(String id) { id == null ? '' : (id.length() <= 6 ? id : id.substring(id.length() - 6)) }

private void forget(String dni) {
    Map b = bindings(); b.remove(dni); atomicState.bindings = b
    Map w = pairWindows(); w.remove(dni); atomicState.pairWindows = w
    Map m = messages(); m.remove(dni); atomicState.messages = m
    Map t = timings(); t.remove(dni); atomicState.timings = t
}

private Map bindings() { (atomicState.bindings ?: [:]) as Map }
private Map pairWindows() { (atomicState.pairWindows ?: [:]) as Map }
private Map messages() { (atomicState.messages ?: [:]) as Map }
private Map timings() { (atomicState.timings ?: [:]) as Map }
