// From repo root with puppeteer-core installed and CHROME_BIN set.
// Real bundled xterm and page handlers, no credentials or remote sessions.
const assert = require('node:assert/strict');
const fs = require('node:fs');
const puppeteer = require('puppeteer-core');

async function run(page) {
    await page.setRequestInterception(true);
    page.on('request', request => {
        const file = 'web' + new URL(request.url()).pathname;
        if (request.isNavigationRequest()) {
            const html = fs.readFileSync('web/templates/terminal.html', 'utf8');
            return request.respond({contentType: 'text/html', body: html.replace('{{.ScrollbackLines}}', '5000')});
        }
        if (file.startsWith('web/static/') && fs.existsSync(file)) {
            const contentType = file.endsWith('.js') ? 'application/javascript' : 'text/css';
            return request.respond({contentType, body: fs.readFileSync(file)});
        }
        return request.respond({contentType: 'application/json', body: '{}'});
    });
    await page.evaluateOnNewDocument(() => {
        window.sent = [];
        window.WebSocket = class {
            static OPEN = 1;
            readyState = 1;
            constructor(url) {
                window.socket = this;
                this.url = url;
                setTimeout(() => this.onopen(), 10);
            }
            send(bytes) {
                if (bytes instanceof Uint8Array) sent.push(new TextDecoder().decode(bytes));
            }
        };
        window.copies = [];
        Object.defineProperty(navigator, 'clipboard', {value: {
            readText: async () => 'one\ntwo',
            writeText: async text => copies.push(text),
        }});
    });
    await page.goto('https://test.invalid/terminal/example/test');
    await page.waitForSelector('#ws-status.connected');
    assert.match(await page.evaluate(() => socket.url), /mode=native&cols=\d+&rows=\d+/);
    for (const modes of ['', '\x1b[?1049h\x1b[?1002h\x1b[?1006h']) {
        await page.evaluate(prefix => {
            const data = new TextEncoder().encode(prefix + '\x1b[?2004hhello world').buffer;
            socket.onmessage({data});
        }, modes);
        await page.waitForFunction(() => document.querySelector('.xterm-rows').textContent.includes('hello'));
        await page.evaluate(() => {
            sent.length = 0;
            const data = new DataTransfer();
            data.setData('text/plain', 'one\ntwo');
            document.querySelector('.xterm-helper-textarea').dispatchEvent(
                new ClipboardEvent('paste', {clipboardData: data, bubbles: true, cancelable: true}));
            document.querySelector('#paste-btn').click();
        });
        const rect = await page.$eval('.xterm-screen', el => el.getBoundingClientRect().toJSON());
        await page.mouse.click(rect.x + 12, rect.y + 8, {button: 'right'});
        await page.click('[data-action="paste"]');
        await new Promise(resolve => setTimeout(resolve, 250));
        assert.deepEqual(await page.evaluate(() => copies), []);
        assert.deepEqual(await page.evaluate(() => sent), Array(3).fill('\x1b[200~one\rtwo\x1b[201~'));
    }
}

(async () => {
    const browser = await puppeteer.launch({executablePath: process.env.CHROME_BIN, args: process.argv.slice(2)});
    try { await run(await browser.newPage()); }
    finally { await browser.close(); }
})().catch(error => { console.error(error); process.exitCode = 1; });
