/*
 * Offline check of hubitat/house-voice-app.groovy: the app runs with Hubitat's calls stubbed (render, state,
 * child devices, clock) and answers made-up Alexa requests. It proves the app's own logic, not the hub or Alexa.
 *
 * Needs Java and the groovy and groovy-json 4.x jars. The app file's path is the one argument. From the repo root:
 *   java -cp "<dir>\groovy-4.0.32.jar;<dir>\groovy-json-4.0.32.jar" groovy.ui.GroovyMain tests\harness.groovy hubitat\house-voice-app.groovy
 * It prints PASS or FAIL per case, then ALL PASS or the number failed.
 */
import groovy.json.*
abstract class HubStub extends Script {
  Map settings = [skillId: 'amzn1.ask.skill.TEST', logInfo: true]
  Map state = [:]
  Map atomicState = [:]
  long clock = 1798617600000L
  List logs = []
  Map log = [info: { logs << 'I ' + it }, warn: { logs << 'W ' + it }]
  Map request = [:]
  List kids = []
  Map lastRender
  long now() { clock }
  def definition(Map m) {}
  def preferences(Closure c) {}
  def mappings(Closure c) {}
  def render(Map m) { lastRender = m; m }
  def getChildDevices() { kids }
  def getChildDevice(String dni) { kids.find { it.deviceNetworkId == dni } }
  def getFullApiServerUrl() { 'https://cloud.example/api/HUB/apps/1' }
  def createAccessToken() { state.accessToken = 'TOKEN' }
  def runIn(n, s) {}
}
class Kid {
  String deviceNetworkId; String displayName; def id; List events = []
  void sendEvent(Map m) { events << m }
}
def cc = new org.codehaus.groovy.control.CompilerConfiguration(); cc.scriptBaseClass = 'HubStub'
def shell = new GroovyShell(this.class.classLoader, new Binding(), cc)
// HubStub must be visible: parse it via the same loader
def app = shell.parse(new File(args[0]))
app.run()
def kid = new Kid(deviceNetworkId: 'house-voice-1', displayName: 'Living Room Echo Speaker', id: 11)
app.kids << kid
int fails = 0
def check = { String name, boolean ok -> println((ok ? 'PASS ' : 'FAIL ') + name); if (!ok) fails++ }
def ts = { long ms -> java.time.Instant.ofEpochMilli(ms).toString().replaceFirst(/\.\d+Z$/, 'Z') }
def post = { Map body -> app.request = [body: JsonOutput.toJson(body)]; app.alexaPost(); app.lastRender }
def launch = { String dev, String skill = 'amzn1.ask.skill.TEST', long t = app.clock ->
  [version: '1.0', context: [System: [application: [applicationId: skill], device: [deviceId: dev]]],
   request: [type: 'LaunchRequest', timestamp: ts(t)]] }
def speech = { Map r -> def j = new JsonSlurper().parseText(r.data); j.response.outputSpeech?.ssml }

check('wrong skill id refused', post(launch('amzn1.ask.device.AAAAAA111111', 'amzn1.ask.skill.OTHER')).status == 400)
check('old timestamp refused', post(launch('amzn1.ask.device.AAAAAA111111', 'amzn1.ask.skill.TEST', app.clock - 151000)).status == 400)
check('timestamp 149 s ok', post(launch('amzn1.ask.device.AAAAAA111111', 'amzn1.ask.skill.TEST', app.clock - 149000)).status == 200)
check('not JSON refused', { app.request = [body: 'nope']; app.alexaPost(); app.lastRender.status == 400 }())
app.settings.skillId = null
check('no skill id set refuses', post(launch('x')).status == 400)
app.settings.skillId = 'amzn1.ask.skill.TEST'
check('unpaired echo told so', speech(post(launch('amzn1.ask.device.AAAAAA111111'))).contains('not paired'))
check('empty text refused', app.houseVoiceKeep(kid, '   ') == false)
check('text kept', app.houseVoiceKeep(kid, 'Dinner <now> & then "bed"') == true)
app.houseVoiceOpened(kid)
// unpaired request while a message waits must NOT bind (AUD condition 2)
check('waiting message not given to unpaired echo', speech(post(launch('amzn1.ask.device.EVIL00999999'))).contains('not paired'))
app.appButtonHandler('btnPair_11')
app.clock += 1500
def r = speech(post(launch('amzn1.ask.device.AAAAAA111111')))
println '  ssml: ' + r
check('paired and spoken, escaped', r == '<speak>Paired. Dinner &lt;now&gt; &amp; then "bed"</speak>')
check('gap recorded 1500 ms', app.atomicState.timings['house-voice-1'].gapMs == 1500)
check('second echo cannot pair after window used', speech(post(launch('amzn1.ask.device.EVIL00999999'))).contains('not paired'))
check('spoken only once', speech(post(launch('amzn1.ask.device.AAAAAA111111'))) == '<speak>Nothing to say.</speak>')
app.houseVoiceKeep(kid, 'Old'); app.clock += 61000
check('too old not spoken', speech(post(launch('amzn1.ask.device.AAAAAA111111'))) == '<speak>Nothing to say.</speak>')
app.appButtonHandler('btnPair_11'); app.clock += 301000
check('pair window closes after 5 min', speech(post(launch('amzn1.ask.device.EVIL00999999'))).contains('not paired'))
app.houseVoiceKeep(kid, ('word ' * 200))
check('capped at 600', app.atomicState.messages['house-voice-1'].text.length() <= 600)
app.settings.sayNothing = false; app.atomicState.messages = [:]
def silent = new JsonSlurper().parseText(post(launch('amzn1.ask.device.AAAAAA111111')).data)
check('silent when off', silent.response.outputSpeech == null && silent.response.shouldEndSession == true)
app.appButtonHandler('btnUnpair_11')
check('unpaired after unpair', app.atomicState.bindings.isEmpty())
check('unpaired echo told so after unpair', speech(post(launch('amzn1.ask.device.AAAAAA111111'))).contains('not paired'))
app.settings.sayNothing = true
app.appButtonHandler('btnPair_11')
post(launch('amzn1.ask.device.AAAAAA111111'))
app.clock += 1000
app.houseVoiceKeep(kid, 'Tom & Jerry <b>')
check('SSML escaped exactly', speech(post(launch('amzn1.ask.device.AAAAAA111111'))) == '<speak>Tom &amp; Jerry &lt;b&gt;</speak>')
check('no token in logs', !app.logs.any { it.contains('TOKEN') })
check('no full device id in logs', !app.logs.any { it.contains('AAAAAA111111') && !it.contains('...111111') } )
app.logs.each { println '  log: ' + it }
println(fails == 0 ? 'ALL PASS' : "${fails} FAILED")


