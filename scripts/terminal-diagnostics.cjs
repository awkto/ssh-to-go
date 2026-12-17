// Run on the tmux host from the repository root. See terminal-diagnostics.md.
const fs = require('node:fs');
const path = require('node:path');
const {randomBytes} = require('node:crypto');
const {execFileSync} = require('node:child_process');
const {once} = require('node:events');
const puppeteer = require('puppeteer-core');
const WS = require('ws');
const probe = require('./probe-browser.cjs');
const delay = ms => new Promise(resolve => setTimeout(resolve, ms));
const tmux = (...args) => execFileSync('tmux', args, {encoding:'utf8'}).trimEnd();

async function run() {
    const [origin, host, ...args] = process.argv.slice(2);
    if (new URL(origin).origin !== origin || !origin.startsWith('https://') || !host)
        throw Error('Expected https://site and a host name');
    const token = fs.readFileSync(0, 'utf8').trim();
    if (!token) throw Error('Pipe an API token to stdin');
    const session = 'probe-' + randomBytes(8).toString('hex');
    const route = '/' + encodeURIComponent(host) + '/' + session;
    const headers = {authorization:'Bearer ' + token};
    const browser = await puppeteer.launch({executablePath:process.env.CHROME_BIN, args});
    // Chrome does not apply Puppeteer request headers to WebSocket upgrades.
    // Constrain the loopback bridge to this one session and browser origin.
    const nonce = randomBytes(32).toString('hex');
    const server = new WS.Server({host:'127.0.0.1', port:0});
    let pane;
    try {
        await once(server, 'listening');
        server.on('connection', (client, req) => {
            const prefix = '/' + nonce;
            if (req.headers.origin !== origin || !req.url.startsWith(prefix + '/ws' + route + '?'))
                return client.close();
            const remote = new WS('wss://' + new URL(origin).host + req.url.slice(prefix.length),
                {headers:{...headers, origin}});
            client.pause();
            remote.once('open', () => client.resume());
            for (const [a,b] of [[client,remote],[remote,client]]) {
                a.on('message',(data,binary) => {
                    if (b.readyState === WS.OPEN) b.send(data,{binary});
                });
                a.on('error', () => a.terminate());
                a.on('close', () => b.close());
            }
        });
        pane = tmux('new-session','-d','-P','-F','#{pane_id}','-s',session,
            'python3',path.join(__dirname,'terminal-probe.py'));
        const capture = () => tmux('capture-pane','-pJ','-S','-','-t',pane);
        const page = await browser.newPage();
        await page.setRequestInterception(true);
        page.on('request', req => req.url().startsWith(origin + '/') ?
            req.continue({headers:{...req.headers(), ...headers}}) : req.abort());
        await page.evaluateOnNewDocument(({origin,proxy}) => {
            window.WebSocket = class extends WebSocket {
                constructor(url) { super(url.replace(origin.replace('https:', 'wss:'), proxy)); }
            };
        }, {origin, proxy:'ws://127.0.0.1:' + server.address().port + '/' + nonce});
        for (const mode of ['control','native']) {
            await page.setViewport({width:1380,height:940});
            await page.goto(origin + '/terminal' + route + '?mode=' + mode);
            await page.waitForSelector('#ws-status.connected', {timeout:5000});
            await delay(600);
            await page.reload();
            const result = await probe(page,capture);
            tmux('send-keys','-t',pane,'-H','1e');
            await delay(300);
            await page.reload();
            const modified = await probe(page,capture,true);
            console.log(mode, 'extended after reload', modified);
            const enter = ['Enter','Shift+Enter','Control+Enter','Control+Shift+Enter'];
            if (enter.some(key => modified[key] === 'missing') ||
                new Set(enter.map(key => modified[key])).size !== 4 ||
                result['Alt+ArrowRight'] !== '1b5b313b3343') {
                console.error('Extended key negotiation failed. Check tmux extended-keys and terminal features.');
                process.exitCode = 1;
            }
            tmux('send-keys','-t',pane,'-H','1f');
            await delay(300);
            await page.setViewport({width:895,height:650});
            await delay(600);
            result.resize = await page.evaluate(() => {
                const text = document.querySelector('.xterm-rows').innerText;
                return text.includes('RX ') && !text.includes('\uFFFD') ? 'ok' : 'missing';
            });
            console.log(mode, result);
            if (Object.values(result).some(v => /^(missing|mismatch)/.test(v))) process.exitCode = 1;
        }
    } finally {
        await browser.close();
        for (const client of server.clients) client.terminate();
        server.close();
        if (pane && tmux('display-message','-pt',pane,'#{pane_current_command}') === 'python3')
            tmux('send-keys','-t',pane,'C-]');
    }
}
run().catch(error => {console.error(error.message); process.exitCode = 1;});
