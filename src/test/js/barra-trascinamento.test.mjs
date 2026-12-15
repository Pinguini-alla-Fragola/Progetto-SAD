/*
 * Trascinamento sulla barra delle sezioni: la pastiglia segue il dito, la voce sotto il dito si accende e al rilascio
 * si apre; un tocco semplice resta un clic; il clic che il sistema manda dopo il trascinamento non apre la voce di
 * partenza; il mouse non trascina. Barra, voci e misure sono finte: tre voci larghe 100 px, da x = 0 a x = 300.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { ATTESA_CLIC_MS, RAGGIUNGI_DITO_MS, SOGLIA_TRASCINAMENTO, collegaTrascinamento } from '../../main/resources/static/js/barra-schede.js';

/** Elenco di classi come classList, per leggere le classi nei controlli. */
function classi() {
    const insieme = new Set();
    return {
        insieme,
        add: nome => insieme.add(nome),
        remove: (...nomi) => nomi.forEach(nome => insieme.delete(nome)),
        contains: nome => insieme.has(nome)
    };
}

function barraFinta() {
    const voci = [];
    const ritardati = [];
    const finestra = Object.assign(new EventTarget(), { requestAnimationFrame: fn => fn() });
    const doc = {
        defaultView: finestra,
        createElement: () => ({ className: '', hidden: false, offsetWidth: 56, style: {}, setAttribute() {} }),
        // Le voci occupano la barra da x = 0 a x = 300 e da y = 0 a y = 64: sopra c'è la pagina.
        elementFromPoint: (x, y) => ({ closest: () => (y >= 0 && y <= 64 ? voci[Math.floor(x / 100)] : null) ?? null })
    };
    const barra = Object.assign(new EventTarget(), {
        ownerDocument: doc,
        classList: classi(),
        catture: [],
        prepend(nodo) { this.cursore = nodo; },
        contains: nodo => voci.includes(nodo),
        setPointerCapture(id) { this.catture.push(id); },
        getBoundingClientRect: () => ({ left: 0, right: 300, top: 0, bottom: 64, width: 300, height: 64 }),
        querySelector(selettore) {
            if (selettore === '.pastiglia') return voci[0].pastiglia;
            if (selettore === 'a[aria-current="page"] .pastiglia') return voci.find(v => v.aperta)?.pastiglia ?? null;
            return null;
        }
    });
    for (let i = 0; i < 3; i++) {
        voci.push({
            nome: ['panoramica', 'richieste', 'notifiche'][i], aperta: i === 0, clic: 0, classList: classi(),
            pastiglia: { getBoundingClientRect: () => ({ left: i * 100 + 22, width: 56, top: 8 }) },
            querySelector(selettore) { return selettore === '.pastiglia' ? this.pastiglia : null; },
            click() {
                this.clic++;
                for (const voce of voci) voce.aperta = voce === this;
            }
        });
    }
    const dito = (tipo, x, { y = 32, id = 1, pointerType = 'touch', isPrimary = true } = {}) =>
        barra.dispatchEvent(Object.assign(new Event(tipo), { clientX: x, clientY: y, pointerId: id, pointerType, isPrimary }));
    /** Il clic che il browser manda da solo dopo il rilascio: isTrusted non si può impostare, si simula. */
    const clicDelSistema = () => {
        const evento = new Event('click', { cancelable: true });
        Object.defineProperty(evento, 'isTrusted', { value: true });
        barra.dispatchEvent(evento);
        return evento;
    };
    const sottoDito = () => voci.filter(v => v.classList.contains('sotto-dito')).map(v => v.nome);
    const collegata = collegaTrascinamento(barra);
    return { barra, voci, dito, clicDelSistema, sottoDito, collegata, ritardati };
}

test('la pastiglia nasce sulla voce aperta, senza scivolare, e da lì in poi scivola', () => {
    const { barra } = barraFinta();
    assert.equal(barra.cursore.className, 'cursore');
    assert.equal(barra.cursore.style.translate, '22px 8px');
    assert.ok(barra.classList.contains('con-cursore'));
    assert.ok(barra.classList.contains('cursore-pronto'));
});

test('trascinando, la pastiglia segue il dito e al rilascio apre la voce sotto il dito', () => {
    const { barra, voci, dito, sottoDito } = barraFinta();
    dito('pointerdown', 50);
    dito('pointermove', 50 + SOGLIA_TRASCINAMENTO - 1);
    assert.ok(!barra.classList.contains('trascinando'), 'sotto la soglia è ancora un tocco');
    dito('pointermove', 150);
    assert.ok(barra.classList.contains('trascinando'));
    assert.deepEqual(barra.catture, [1], 'il dito resta della barra anche se esce dai suoi bordi');
    assert.equal(barra.cursore.style.translate, '122px 8px');
    assert.deepEqual(sottoDito(), ['richieste']);
    dito('pointermove', 250);
    assert.deepEqual(sottoDito(), ['notifiche']);
    dito('pointerup', 250);
    assert.equal(voci[2].clic, 1);
    assert.ok(!barra.classList.contains('trascinando'));
    assert.deepEqual(sottoDito(), []);
    assert.equal(barra.cursore.style.translate, '222px 8px', 'la pastiglia si aggancia alla voce aperta');
});

test('la pastiglia non esce dalla barra quando il dito va oltre il bordo', () => {
    const { barra, dito } = barraFinta();
    dito('pointerdown', 50);
    dito('pointermove', -80);
    assert.equal(barra.cursore.style.translate, '4px 8px');
    dito('pointermove', 420);
    assert.equal(barra.cursore.style.translate, '240px 8px');
});

test('il clic del sistema dopo il trascinamento non apre la voce di partenza', async () => {
    const { voci, dito, clicDelSistema } = barraFinta();
    dito('pointerdown', 50);
    dito('pointermove', 150);
    dito('pointerup', 150);
    const evento = clicDelSistema();
    assert.equal(evento.defaultPrevented, true);
    assert.equal(voci[0].clic, 0);
    await new Promise(resolve => setTimeout(resolve));
    assert.equal(clicDelSistema().defaultPrevented, false, 'il clic successivo è di nuovo un tocco');
});

test('un tocco semplice resta un clic normale', () => {
    const { voci, dito, clicDelSistema } = barraFinta();
    dito('pointerdown', 150);
    dito('pointermove', 152);
    dito('pointerup', 152);
    assert.equal(clicDelSistema().defaultPrevented, false);
    assert.equal(voci[1].clic, 0, 'il clic arriva dal browser, non dalla barra');
});

test('il mouse, un secondo dito o un dito annullato non trascinano', () => {
    const { barra, voci, dito } = barraFinta();
    dito('pointerdown', 50, { pointerType: 'mouse' });
    dito('pointermove', 150, { pointerType: 'mouse' });
    assert.ok(!barra.classList.contains('trascinando'));
    dito('pointerdown', 50, { isPrimary: false });
    dito('pointermove', 150, { isPrimary: false });
    assert.ok(!barra.classList.contains('trascinando'));
    dito('pointerdown', 50);
    dito('pointermove', 150);
    dito('pointercancel', 150);
    dito('pointerup', 150);
    assert.ok(!barra.classList.contains('trascinando'));
    assert.deepEqual(voci.map(v => v.clic), [0, 0, 0]);
    assert.equal(barra.cursore.style.translate, '22px 8px');
});

test('rilasciando fuori dalle voci la pastiglia torna sulla voce aperta senza aprire nulla', () => {
    const { barra, voci, dito } = barraFinta();
    dito('pointerdown', 50);
    dito('pointermove', 350);
    dito('pointerup', 350);
    assert.deepEqual(voci.map(v => v.clic), [0, 0, 0]);
    assert.equal(barra.cursore.style.translate, '22px 8px');
});

test('ogni nuova voce raggiunta trascinando vibra una volta, nell\u2019app con il plugin', t => {
    const vibrazioni = [];
    const capacitor = {
        isPluginAvailable: nome => nome === 'Haptics',
        Plugins: { Haptics: { impact: opzioni => { vibrazioni.push(opzioni.style); return Promise.resolve(); } } }
    };
    globalThis.Capacitor = capacitor;
    t.after(() => { delete globalThis.Capacitor; });
    const { dito } = barraFinta();
    dito('pointerdown', 50);
    dito('pointermove', 60);
    dito('pointermove', 70);
    dito('pointermove', 150);
    dito('pointermove', 160);
    dito('pointerup', 160);
    assert.deepEqual(vibrazioni, ['LIGHT'], 'solo Richieste: Panoramica è accesa dal tocco iniziale e il rilascio non vibra');
});

test('passando su una voce e uscendo dalla barra, di lato o verso l\u2019alto, al rilascio non si apre nulla', () => {
    for (const uscita of [{ x: 299.5, y: 32, oltre: 310 }, { x: 150, y: -40 }]) {
        const { barra, voci, dito, sottoDito } = barraFinta();
        dito('pointerdown', 50);
        dito('pointermove', 150);
        assert.deepEqual(sottoDito(), ['richieste']);
        dito('pointermove', uscita.oltre ?? uscita.x, { y: uscita.y });
        assert.deepEqual(sottoDito(), [], 'fuori dalla barra nessuna voce resta accesa');
        dito('pointerup', uscita.oltre ?? uscita.x, { y: uscita.y });
        assert.deepEqual(voci.map(v => v.clic), [0, 0, 0], JSON.stringify(uscita));
        assert.equal(barra.cursore.style.translate, '22px 8px', 'la pastiglia torna sulla sezione aperta');
    }
});

test('all\u2019inizio del trascinamento la pastiglia raggiunge il dito, poi lo segue senza ritardo fino al rilascio', t => {
    t.mock.timers.enable({ apis: ['setTimeout'] });
    const { barra, dito } = barraFinta();
    dito('pointerdown', 50);
    dito('pointermove', 70);
    assert.ok(barra.classList.contains('trascinando'));
    assert.ok(!barra.classList.contains('segue-dito'), 'prima la raggiunge con un breve scivolamento');
    t.mock.timers.tick(RAGGIUNGI_DITO_MS);
    assert.ok(barra.classList.contains('segue-dito'));
    dito('pointerup', 150);
    assert.ok(!barra.classList.contains('trascinando') && !barra.classList.contains('segue-dito'));

    // Un trascinamento brevissimo non lascia il segno al successivo.
    dito('pointerdown', 50);
    dito('pointermove', 70);
    dito('pointercancel', 70);
    t.mock.timers.tick(RAGGIUNGI_DITO_MS);
    assert.ok(!barra.classList.contains('segue-dito'));
});

test('toccando una voce la pastiglia ci va sotto ingrandita e ci resta mentre la voce si apre', t => {
    t.mock.timers.enable({ apis: ['setTimeout'] });
    const { barra, voci, dito } = barraFinta();
    dito('pointerdown', 150);
    assert.ok(barra.classList.contains('premuta'), 'il dito sulla voce la ingrandisce');
    assert.equal(barra.cursore.style.translate, '122px 8px');
    dito('pointerup', 150);
    assert.ok(!barra.classList.contains('premuta'), 'al rilascio torna alla sua misura');
    assert.equal(barra.cursore.style.translate, '122px 8px', 'e aspetta il clic invece di tornare indietro');
    voci[1].click();
    t.mock.timers.tick(ATTESA_CLIC_MS);
    assert.equal(barra.cursore.style.translate, '122px 8px', 'la voce toccata ora è aperta');
});

test('se dopo il tocco il clic non arriva, la pastiglia torna sulla voce aperta', t => {
    t.mock.timers.enable({ apis: ['setTimeout'] });
    const { barra, voci, dito } = barraFinta();
    dito('pointerdown', 250);
    dito('pointerup', 250);
    t.mock.timers.tick(ATTESA_CLIC_MS);
    assert.equal(barra.cursore.style.translate, '22px 8px');
    assert.deepEqual(voci.map(v => v.clic), [0, 0, 0]);

    // Fuori dalle voci il dito non ingrandisce nulla.
    dito('pointerdown', 150, { y: -20 });
    assert.ok(!barra.classList.contains('premuta'));
});

test('un nuovo tocco entro l’attesa del clic annulla il ritorno della pastiglia del tocco precedente', t => {
    t.mock.timers.enable({ apis: ['setTimeout'] });
    const { barra, dito } = barraFinta();
    dito('pointerdown', 250);
    dito('pointerup', 250);
    t.mock.timers.tick(ATTESA_CLIC_MS / 2);
    dito('pointerdown', 150);
    t.mock.timers.tick(ATTESA_CLIC_MS);
    assert.ok(barra.classList.contains('premuta'));
    assert.equal(barra.cursore.style.translate, '122px 8px', 'resta sotto il dito ancora giù');
    dito('pointerup', 150);
    t.mock.timers.tick(ATTESA_CLIC_MS);
    assert.equal(barra.cursore.style.translate, '22px 8px', 'senza clic torna comunque sulla voce aperta');
});
