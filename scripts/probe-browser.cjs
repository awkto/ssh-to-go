// Pass an authenticated Puppeteer page attached to terminal-probe.py.
// Never run on an ordinary shell. The fixture is the foreground process.
const {createHash} = require('node:crypto');
const delay = ms => new Promise(resolve => setTimeout(resolve, ms));

module.exports = async function probe(page, capture, extended = false) {
    const results = {};
    const check = async (name, action, expected) => {
        const before = capture();
        if (!before.includes('TERMINAL-PROBE')) throw Error('missing test fixture');
        await action();
        let after;
        for (let i = 0; i < 40; i++) {
            await delay(100);
            after = capture();
            if (after !== before && /RX /.test(after.slice(before.length))) break;
        }
        const line = after.slice(before.length).trim();
        const [prefix, size, digest, hex] = line.split(' ');
        results[name] = expected === undefined ? hex || 'missing' :
            prefix === 'RX' && digest === createHash('sha256').update(expected).digest('hex')
                ? 'ok' : 'mismatch (' + size + ' bytes)';
    };
    await page.waitForSelector('#ws-status.connected', {timeout: 5000});
    await page.focus('.xterm-helper-textarea');
    await delay(500);
    const keysToTest = extended ? ['Enter','Shift+Enter','Control+Enter','Control+Shift+Enter','Control+Backspace'] : ['Enter','Shift+Enter','Control+Enter','Control+ArrowLeft','Alt+ArrowRight',
        'Control+Backspace','Control+Delete','Home','End','PageUp','PageDown','Escape','Alt+b','Control+c'];
    for (const key of keysToTest) {
        await check(key, async () => {
            const keys = key.split('+');
            const last = keys.pop();
            for (const mod of keys) await page.keyboard.down(mod);
            await page.keyboard.press(last);
            for (const mod of keys.reverse()) await page.keyboard.up(mod);
        });
    }
    if (extended) return results;
    for (const [name, text] of [['multiline','one\n\ttwo 🌏'],['large','λ🌏abc'.repeat(9000)]]) {
        await check(name, () => page.evaluate(value => {
            const clipboardData = new DataTransfer();
            clipboardData.setData('text/plain', value);
            document.querySelector('.xterm-helper-textarea').dispatchEvent(
                new ClipboardEvent('paste', {clipboardData, bubbles:true, cancelable:true}));
        }, text), '\x1b[200~' + text.replaceAll('\n','\r') + '\x1b[201~');
    }
    return results;
};
