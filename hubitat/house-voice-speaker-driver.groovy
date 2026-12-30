/**
 * House Voice Speaker: one per Echo that should talk. A child device of the House Voice app.
 *
 * speak("...") or deviceNotification("...") hands the text to the House Voice app, which keeps it for
 * the Echo, then this device's contact opens for 10 seconds. Share this device with Alexa through
 * Hubitat's Amazon Echo Skill app, and make an Alexa routine: when it opens, run the skill on that Echo.
 *
 * The device sends no command to anything. It holds no text itself.
 */
metadata {
    definition(name: 'House Voice Speaker', namespace: 'gordonthelander', author: 'Gordon Thelander') {
        capability 'Actuator'
        capability 'Sensor'
        capability 'Speech Synthesis'
        capability 'Notification'
        capability 'Contact Sensor'
        attribute 'messageStatus', 'string'
        attribute 'pairedEcho', 'string'
    }
    preferences {
        input name: 'openSeconds', type: 'number', title: 'Seconds the contact stays open', defaultValue: 10, range: '3..60'
    }
}

void installed() {
    sendEvent(name: 'contact', value: 'closed')
    sendEvent(name: 'messageStatus', value: 'none')
    sendEvent(name: 'pairedEcho', value: 'not paired')
}

void updated() { }

void speak(String text, Number volume = null, String voice = null) { hand(text) }

void deviceNotification(String text) { hand(text) }

private void hand(String text) {
    if (!parent?.houseVoiceKeep(device, text)) return
    if (device.currentValue('contact') == 'open') {
        // A routine fires on the change to open, so close first and open again a moment later.
        sendEvent(name: 'contact', value: 'closed', descriptionText: "${device.displayName} closed for the next message")
        runIn(2, 'openNow')
    } else {
        openNow()
    }
}

void openNow() {
    sendEvent(name: 'contact', value: 'open', descriptionText: "${device.displayName} opened: a message is waiting")
    parent?.houseVoiceOpened(device)
    Integer s = (settings.openSeconds ?: 10) as Integer
    runIn(Math.max(3, Math.min(60, s)), 'closeNow')
}

void closeNow() {
    sendEvent(name: 'contact', value: 'closed')
}
