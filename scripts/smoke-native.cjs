// From repo root with puppeteer-core installed and CHROME_BIN set.
// Real bundled xterm and page handlers, no credentials or remote sessions.
const assert = require('node:assert/strict');
const fs = require('node:fs');
const puppeteer = require('puppeteer-core');

async function run(page) {
    await page.setRequestInterception(true);
    page.on('request', request => {
        const file = 'web' + new URL(request.url()).pathname;
        if (file.endsWith('/paste-image')) {
            return request.respond({contentType:'application/json',body:JSON.stringify({path:'/tmp/fixture.png'})});
        }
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
                else if (["paste","modified-enter"].includes(JSON.parse(bytes).type)) sent.push(JSON.parse(bytes));
            }
        };
        window.opened = [];
        window.open = url => opened.push(url);
        window.copies = [];
        Object.defineProperty(navigator, 'clipboard', {value: {
            readText: async () => 'one\ntwo',
            writeText: async text => copies.push(text),
        }});
    });
    await page.goto('https://test.invalid/terminal/example/test');
    await page.waitForSelector('#ws-status.connected');
    assert.match(await page.evaluate(() => socket.url), /mouse=off&mode=control/);
    await page.evaluate(() => {
        const text = 'history line\r\n'.repeat(100) + 'last line';
        socket.onmessage({data: new TextEncoder().encode(text).buffer});
    });
    await page.waitForFunction(() => document.querySelector('.xterm-rows').textContent.includes('last line'));
    await page.mouse.move(150, 150);
    await page.mouse.wheel({deltaY: -120});
    await page.waitForFunction(() => !document.querySelector('.xterm-rows').textContent.includes('last line'), {timeout: 2000});
    assert.deepEqual(await page.evaluate(() => sent), []);
    await page.evaluate(() => {
        const clipboardData = new DataTransfer();
        clipboardData.setData('text/plain', 'one\n\ttwo 🌏');
        document.querySelector('.xterm-helper-textarea').dispatchEvent(
            new ClipboardEvent('paste', {clipboardData, bubbles:true, cancelable:true}));
        document.querySelector('#paste-btn').click();
    });
    await page.waitForFunction(() => sent.length === 2, {timeout: 2000});
    assert.deepEqual(await page.evaluate(() => sent), [
        {type: 'paste', data: 'one\n\ttwo 🌏'}, {type: 'paste', data: 'one\ntwo'}
    ]);
    await page.evaluate(() => {
        const clipboardData = new DataTransfer();
        clipboardData.items.add(new File(['fixture'], 'shot.png', {type:'image/png'}));
        document.querySelector('.xterm-helper-textarea').dispatchEvent(
            new ClipboardEvent('paste', {clipboardData, bubbles:true, cancelable:true}));
    });
    await page.waitForFunction(() => sent.length === 3, {timeout: 3000});
    assert.deepEqual(await page.evaluate(() => sent[2]), {type:'paste',data:'/tmp/fixture.png '});
    const modifiedEnter = async () => {
        await page.focus('.xterm-helper-textarea');
        await page.evaluate(() => { sent.length = 0; });
        await page.keyboard.down('Shift');
        await page.keyboard.press('Enter');
        await page.keyboard.up('Shift');
        return page.evaluate(() => sent);
    };
    assert.deepEqual(await modifiedEnter(), [{type:'modified-enter', data:'S-Enter'}]);
    await page.goto('https://test.invalid/terminal/example/test?mode=native');
    await page.waitForSelector('#ws-status.connected');
    assert.match(await page.evaluate(() => socket.url), /mode=native&cols=\d+&rows=\d+/);
    assert.deepEqual(await modifiedEnter(), ['\r']);
    for (const [mode, expected] of [['4;2', '\x1b[27;2;13~'], ['4;0', '\r']]) {
        await page.evaluate(mode => {
            socket.onmessage({data:new TextEncoder().encode('\x1b[>' + mode + 'm').buffer});
        }, mode);
        await new Promise(resolve => setTimeout(resolve, 100));
        assert.deepEqual(await modifiedEnter(), [expected]);
    }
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
    // Mouse-reporting TUIs must not receive either half of a local gesture.
    const url = 'https://test.invalid/' + 'long/'.repeat(24) + '?mode=control';
    await page.evaluate(url => {
        sent.length = 0;
        const data = new TextEncoder().encode('\x1b[2J\x1b[Hcopythis ' + url).buffer;
        socket.onmessage({data});
    }, url);
    await page.waitForFunction(() => document.querySelector('.xterm-rows').textContent.includes('?mode=control'));
    const rect = await page.$eval('.xterm-screen', el => el.getBoundingClientRect().toJSON());
    const cols = await page.evaluate(() => Number(new URL(socket.url).searchParams.get('cols')));
    const cell = rect.width / cols;
    const y = rect.y + 8;
    await page.mouse.move(rect.x + 1, y);
    await page.mouse.down();
    await page.mouse.move(rect.x + 8 * cell, y, {steps: 10});
    await page.mouse.up();
    assert.deepEqual(await page.evaluate(() => copies), ['copythis']);
    const linkX = rect.x + 15 * cell;
    await page.mouse.move(linkX, y + 48);
    await page.mouse.move(linkX + 15, y);
    await page.mouse.move(linkX, y);
    await new Promise(resolve => setTimeout(resolve, 120));
    await page.mouse.click(linkX, y, {button: 'right'});
    await page.click('[data-action="copy-link"]');
    assert.equal(await page.evaluate(() => copies.at(-1)), url);
    await page.mouse.move(linkX + 15, y);
    await page.mouse.move(linkX, y);
    await new Promise(resolve => setTimeout(resolve, 120));
    await page.mouse.click(linkX, y);
    assert.deepEqual(await page.evaluate(() => opened), [url]);
    assert.deepEqual(await page.evaluate(() => sent), []);
    await page.mouse.click(linkX, y, {button: 'middle'});
    assert.deepEqual(await page.evaluate(() => opened), [url, url]);
    assert.deepEqual(await page.evaluate(() => sent), []);
    for (const [deltaY, count] of [[-100, 2], [100, 2], [-32, 1]]) {
        await page.mouse.wheel({deltaY});
        await page.waitForFunction(() => sent.length > 0, {timeout: 2000});
        const report = await page.evaluate(() => sent.splice(0).join(''));
        const button = deltaY < 0 ? 64 : 65;
        assert.equal(report.split('\x1b[<' + button + ';').length - 1, count);
    }
    await page.keyboard.down('Alt');
    await page.mouse.click(linkX, y);
    await page.keyboard.up('Alt');
    assert.equal(await page.evaluate(() => sent.filter(v => v.startsWith('\x1b[<')).length), 2);
    await page.mouse.click(rect.x + cell, y, {button: 'middle'});
    assert.equal(await page.evaluate(() => sent.filter(v => v.startsWith('\x1b[<')).length), 4);
    assert.deepEqual(await page.evaluate(() => opened), [url, url]);
    await page.goto('https://test.invalid/terminal/example/test?osc52=ask');
    await page.waitForSelector('#ws-status.connected');
    const osc = value => page.evaluate(payload => {
        socket.onmessage({data:new TextEncoder().encode('\x1b]52;c;' + payload + '\x07').buffer});
    }, value);
    await osc('?');
    await osc('invalid!');
    await new Promise(resolve => setTimeout(resolve, 100));
    assert.deepEqual(await page.evaluate(() => [sent, copies]), [[], []]);
    for (const accept of [false,true]) {
        await osc(Buffer.from('review 🌏').toString('base64'));
        await new Promise(resolve => setTimeout(resolve, 100));
        await page.mouse.click(rect.x + 10, y, {button:'right'});
        assert.deepEqual(await page.evaluate(() => copies), []);
        page.once('dialog', dialog => accept ? dialog.accept() : dialog.dismiss());
        await page.click('[data-action="remote-copy"]');
        assert.deepEqual(await page.evaluate(() => copies), accept ? ['review 🌏'] : []);
    }

}

(async () => {
    const browser = await puppeteer.launch({executablePath: process.env.CHROME_BIN, args: process.argv.slice(2)});
    try { await run(await browser.newPage()); }
    finally { await browser.close(); }
})().catch(error => { console.error(error); process.exitCode = 1; });
