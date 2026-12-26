// Players for run.py. Reads one JSON command per line and prints what each player receives.
// node bots.js <port> <version> [protocol number], with minecraft-protocol in NODE_PATH
const mc = require('minecraft-protocol')
const [port, version, number] = process.argv.slice(2)
const data = require('minecraft-data')(version)
const protocol = +number || data.version.version
if (protocol === 4) { // 1.7.2, which the library doesn't know, doesn't send skins with players
  const spawn = data.protocol.play.toClient.types.packet_named_entity_spawn
  spawn[1] = spawn[1].filter(field => field.name !== 'data')
}
const eyes = protocol < 47 ? 1.62 : 0 // 1.7 is told where its eyes are, later versions where the feet are
const players = {}
const say = (name, type, text) => console.log(JSON.stringify({ name, type, text }))

// flattens a chat component, keeping translation keys, so that no language file is needed
const flat = c => typeof c === 'string' ? c : Array.isArray(c) ? c.map(flat).join('')
  : (c.text || c[''] || '') + (c.translate ? `<${c.translate}>` : '') + (c.with || []).map(w => ` ${flat(w)}`).join('') + (c.extra || []).map(flat).join('')

// Forge for 1.7 only lets clients in that answer its own handshake. Later ones let vanilla clients in, unless
// a mod wants to be on the client too. FORGE_MODS are the mods to claim, as id@version,id@version
const mods = [['FML', '1'], ['Forge', '1'], ...(process.env.FORGE_MODS || '').split(',').filter(Boolean).map(mod => mod.split('@'))]
const forgeClient = protocol < 47 || mods.length > 2
const forge = (c, data) => {
  const send = (...bytes) => c.write('custom_payload', { channel: 'FML|HS', data: Buffer.from(bytes) })
  const string = text => [text.length, ...Buffer.from(text)]
  const [message, phase] = [data.readInt8(0), data.readInt8(1)]
  if (message === 0) {
    c.write('custom_payload', { channel: 'REGISTER', data: Buffer.from('FML|HS\0FML\0FML|MP\0FORGE') })
    send(1, phase)
    send(2, mods.length, ...mods.flat().flatMap(string))
  } else if (message === 3 && protocol >= 47 && phase === 1) { // there are more registries to come
  } else if (message === 2 || message === 3) send(-1, message)
  else if (message === -1) send(-1, phase === 2 ? 4 : 5)
}

// what happens if a player clicks on a message, as far as a client of this age can tell
const clicks = (name, c) => {
  if (!c || typeof c !== 'object') return
  const event = protocol < 770 ? c.clickEvent : c.click_event
  if (event) say(name, 'click', event.value || event.command || event.url)
  Object.values(c).forEach(part => clicks(name, part))
}

const actions = {
  join ({ name }) {
    const options = { host: '127.0.0.1', port: +port, username: name, auth: 'offline', version, keepAlive: true, hideErrors: true }
    const c = players[name] = mc.createClient(options)
    options.protocolVersion = protocol
    if (forgeClient && protocol >= 47) c.tagHost = '\0FML\0'
    const end = reason => { if (players[name] === c) delete players[name]; say(name, 'end', String(reason)) }
    const read = text => { let m; try { m = JSON.parse(text) } catch { m = text } say(name, 'chat', flat(m)); clicks(name, m) }
    if (protocol < 759) c.on('chat', p => read(p.message)); else c.on('systemChat', p => read(p.formattedMessage))
    c.on('custom_payload', p => { if (forgeClient && p.channel === 'FML|HS') forge(c, p.data) })
    c.on('tab_complete', p => say(name, 'tab', p.matches.map(m => typeof m === 'string' ? m : m.match).join(' ')))
    c.on('declare_commands', p => say(name, 'commands', ` ${p.nodes[p.rootIndex].children.map(i => p.nodes[i].extraNodeData.name).join(' ')} `))
    c.on('login', p => { say(name, 'login', `${p.dimension}`); say(name, 'mode', `${p.gameMode}`) })
    c.on('respawn', p => say(name, 'world', `${p.dimension}`))
    c.on('game_state_change', p => { if (p.reason === 'change_game_mode') say(name, 'mode', `${p.gameMode}`) })
    c.on('update_health', p => { if (p.health <= 0) { say(name, 'died', ''); c.write('client_command', { payload: 'perform_respawn', actionId: 'perform_respawn' }) } })
    c.on('position', p => {
      c.at = p
      if (p.teleportId !== undefined) c.write('teleport_confirm', { teleportId: p.teleportId })
      say(name, 'position', `${Math.floor(p.x)} ${Math.floor(p.y - eyes + 0.01)} ${Math.floor(p.z)}`)
    })
    // an old server only looks for portals when a player moves
    if (protocol <= 340) c.walk = setInterval(() => {
      if (!c.at || c.state !== 'play') return
      const { x, y, z } = c.at
      try { c.write('position', { x, stance: y - eyes, y, z, onGround: true }) } catch {}
    }, 50)
    c.on('kick_disconnect', p => end(p.reason)); c.on('disconnect', p => end(p.reason))
    c.on('end', r => { clearInterval(c.walk); if (players[name] === c) end(r) }); c.on('error', e => say(name, 'error', e.message))
  },
  chat ({ name, text }) { if (protocol < 759) players[name].write('chat', { message: text }); else players[name].chat(text) },
  tab ({ name, text }) {
    players[name].write('tab_complete', protocol < 47 ? { text } : protocol >= 393 ? { transactionId: 1, text } : { text, assumeCommand: false, lookedAtBlock: undefined, block: undefined })
  },
  quit ({ name }) { players[name].end('bye') }
}
require('readline').createInterface({ input: process.stdin }).on('line', line => {
  const command = JSON.parse(line)
  try { actions[command.do](command) } catch (e) { say(command.name, 'error', e.stack) }
}).on('close', () => process.exit(0))
