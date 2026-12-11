import { test, describe } from 'node:test';
import assert from 'node:assert/strict';

import { API_DISPOSITIVO, MASSIMO_AVVISI_DESKTOP, collegaNotificheSistema, percorsoInterno }
    from '../../main/resources/static/js/notifiche-sistema.js';

/*
Notifiche del sistema nelle app (notifiche-sistema.js), con Capacitor, server e finestra finti.
Tecniche: classi di equivalenza su dove gira la pagina (Android con e senza Firebase, desktop, browser), sul permesso
(concesso, da chiedere, negato) e sugli indirizzi degli avvisi (interni, esterni, malformati); registrazione del
token una volta per pagina e di nuovo dopo uscita e nuovo accesso nella stessa WebView.
*/

const ORIGINE = 'https://demo.picus.test';
const NOTIFICA = '0d6f4a52-7f3a-4a1e-9a0e-5b0c1d2e3f40';

function memoria() {
    const valori = new Map();
    return { getItem: chiave => valori.get(chiave) ?? null, setItem: (chiave, valore) => valori.set(chiave, valore) };
}

function server(risposte = {}) {
    const chiamate = [];
    const leggi = async (url, opzioni = {}) => {
        chiamate.push({ url, ...opzioni });
        const risposta = risposte[url];
        if (risposta instanceof Error) throw risposta;
        return risposta ?? null;
    };
    return { chiamate, leggi };
}

function android({ firebase = true, permesso = 'granted', dopoRichiesta = 'granted' } = {}) {
    const ascoltatori = {};
    const registrazioni = [];
    const richieste = [];
    const push = {
        addListener: async (evento, funzione) => { ascoltatori[evento] = funzione; },
        checkPermissions: async () => ({ receive: permesso }),
        requestPermissions: async () => { richieste.push(true); return { receive: dopoRichiesta }; },
        register: async () => registrazioni.push(true)
    };
    const capacitor = {
        getPlatform: () => 'android',
        Plugins: { NotifichePicus: { stato: async () => ({ firebase }) }, PushNotifications: push }
    };
    return { capacitor, ascoltatori, registrazioni, richieste };
}

function finestra(extra = {}) {
    const aperte = [];
    return {
        aperte,
        sessionStorage: memoria(),
        location: { origin: ORIGINE, assign: percorso => aperte.push(percorso) },
        navigator: { userAgent: 'Mozilla/5.0 Chrome/140' },
        focus: () => {},
        ...extra
    };
}

describe('percorsoInterno', () => {
    test('accetta solo percorsi di PICUS', () => {
        assert.equal(percorsoInterno('/richieste/1?da=coda#x', ORIGINE), '/richieste/1?da=coda#x');
        assert.equal(percorsoInterno('//altro.example/x', ORIGINE), null);
        assert.equal(percorsoInterno('https://altro.example/x', ORIGINE), null);
        assert.equal(percorsoInterno('/\\altro.example', ORIGINE), null);
        assert.equal(percorsoInterno('javascript:alert(1)', ORIGINE), null);
        assert.equal(percorsoInterno(undefined, ORIGINE), null);
    });
});

describe('app Android', () => {
    test('con il permesso registra il token sul server una volta per pagina', async () => {
        const telefono = android();
        const pagina = finestra({ Capacitor: telefono.capacitor });
        const { chiamate, leggi } = server();

        assert.equal(await collegaNotificheSistema({ finestra: pagina, leggi }), 'android');
        assert.equal(telefono.registrazioni.length, 1);
        assert.equal(telefono.richieste.length, 0);
        await telefono.ascoltatori.registration({ value: 'token-1' });
        await telefono.ascoltatori.registration({ value: 'token-1' });
        await telefono.ascoltatori.registration({ value: 'token-2' });

        assert.deepEqual(chiamate.map(c => [c.url, c.method, c.body?.token]),
            [[API_DISPOSITIVO, 'PUT', 'token-1'], [API_DISPOSITIVO, 'PUT', 'token-2']]);
    });

    test('dopo uscita e nuovo accesso nella stessa WebView il token invariato si registra di nuovo', async () => {
        const memoriaCondivisa = memoria();
        const { chiamate, leggi } = server();
        for (let accesso = 0; accesso < 2; accesso++) {
            const telefono = android();
            const pagina = finestra({ Capacitor: telefono.capacitor, sessionStorage: memoriaCondivisa });
            await collegaNotificheSistema({ finestra: pagina, leggi });
            await telefono.ascoltatori.registration({ value: 'token-1' });
        }

        assert.deepEqual(chiamate.map(c => [c.url, c.method, c.body?.token]),
            [[API_DISPOSITIVO, 'PUT', 'token-1'], [API_DISPOSITIVO, 'PUT', 'token-1']]);
    });

    test('chiede il permesso quando serve e non registra se viene negato', async () => {
        const concesso = android({ permesso: 'prompt', dopoRichiesta: 'granted' });
        await collegaNotificheSistema({ finestra: finestra({ Capacitor: concesso.capacitor }), leggi: server().leggi });
        assert.equal(concesso.richieste.length, 1);
        assert.equal(concesso.registrazioni.length, 1);

        const negato = android({ permesso: 'prompt-with-rationale', dopoRichiesta: 'denied' });
        await collegaNotificheSistema({ finestra: finestra({ Capacitor: negato.capacitor }), leggi: server().leggi });
        assert.equal(negato.registrazioni.length, 0);

        const giaNegato = android({ permesso: 'denied' });
        await collegaNotificheSistema({ finestra: finestra({ Capacitor: giaNegato.capacitor }), leggi: server().leggi });
        assert.equal(giaNegato.richieste.length, 0);
        assert.equal(giaNegato.registrazioni.length, 0);
    });

    test('un\'app costruita senza Firebase non chiede il permesso', async () => {
        const telefono = android({ firebase: false, permesso: 'prompt' });

        assert.equal(await collegaNotificheSistema({ finestra: finestra({ Capacitor: telefono.capacitor }) }), null);
        assert.equal(telefono.richieste.length, 0);
        assert.equal(telefono.registrazioni.length, 0);
    });

    test('un token rifiutato dal server si riprova alla pagina dopo', async () => {
        const telefono = android();
        const pagina = finestra({ Capacitor: telefono.capacitor });
        const { chiamate, leggi } = server({ [API_DISPOSITIVO]: new Error('409') });
        await collegaNotificheSistema({ finestra: pagina, leggi });

        await telefono.ascoltatori.registration({ value: 'token-1' });
        await telefono.ascoltatori.registration({ value: 'token-1' });

        assert.equal(chiamate.length, 2);
    });

    test('il tocco su un avviso segna la notifica come letta e apre la sua pagina', async () => {
        const telefono = android();
        const pagina = finestra({ Capacitor: telefono.capacitor });
        const { chiamate, leggi } = server();
        await collegaNotificheSistema({ finestra: pagina, leggi });

        await telefono.ascoltatori.pushNotificationActionPerformed({
            notification: { data: { indirizzo: '/richieste/abc?da=coda', notifica: NOTIFICA } }
        });

        assert.deepEqual(chiamate.map(c => [c.url, c.method]), [[`/api/notifiche/${NOTIFICA}/lettura`, 'POST']]);
        assert.deepEqual(pagina.aperte, ['/richieste/abc?da=coda']);
    });

    test('un avviso con un indirizzo esterno non apre nulla', async () => {
        const telefono = android();
        const pagina = finestra({ Capacitor: telefono.capacitor });
        const { chiamate, leggi } = server();
        await collegaNotificheSistema({ finestra: pagina, leggi });

        await telefono.ascoltatori.pushNotificationActionPerformed({
            notification: { data: { indirizzo: 'https://altro.example', notifica: NOTIFICA } }
        });

        assert.equal(chiamate.length, 0);
        assert.deepEqual(pagina.aperte, []);
    });
});

describe('app desktop e browser', () => {
    function desktop({ permesso = 'granted', nascosta = true } = {}) {
        const avvisi = [];
        class Notifica {
            static permission = permesso;
            constructor(titolo, opzioni) {
                this.titolo = titolo;
                this.opzioni = opzioni;
                avvisi.push(this);
            }
        }
        const documento = new EventTarget();
        documento.hidden = nascosta;
        documento.hasFocus = () => !nascosta;
        const pagina = finestra({
            Notification: Notifica, document: documento,
            navigator: { userAgent: 'Mozilla/5.0 Chrome/140 PICUS-App/1.0.2 (Windows)' }
        });
        return { pagina, avvisi, documento };
    }

    const elenco = {
        elementi: [{ id: NOTIFICA, tipo: 'ACCORDO_CONFERMATO', richiestaId: 'r1' }]
    };

    async function aspetta() {
        await new Promise(fatto => setTimeout(fatto, 0));
    }

    test('con la finestra in secondo piano una notifica nuova diventa un avviso; il clic apre la pagina', async () => {
        const { pagina, avvisi, documento } = desktop();
        const { chiamate, leggi } = server({ '/api/notifiche?nonLette=true&dimensione=1': elenco });
        assert.equal(await collegaNotificheSistema({ finestra: pagina, leggi, centro: { area: 'opt' } }), 'desktop');

        documento.dispatchEvent(new CustomEvent('notifiche:nuove', { detail: { nuove: 1 } }));
        await aspetta();
        documento.dispatchEvent(new CustomEvent('notifiche:nuove', { detail: { nuove: 1 } }));
        await aspetta();

        assert.equal(avvisi.length, 1, 'la stessa notifica non si ripete');
        assert.equal(avvisi[0].titolo, 'Accordo confermato');
        assert.equal(avvisi[0].opzioni.tag, NOTIFICA);
        assert.equal(chiamate[0].automatica, true);
        await avvisi[0].onclick();
        await aspetta();
        assert.deepEqual(pagina.aperte, ['/richieste/r1']);
    });

    test('con la finestra davanti, senza permesso o con molte notifiche nuove: niente o pochi avvisi', async () => {
        const davanti = desktop({ nascosta: false });
        const primo = server();
        await collegaNotificheSistema({ finestra: davanti.pagina, leggi: primo.leggi, centro: { area: 'opt' } });
        davanti.documento.dispatchEvent(new CustomEvent('notifiche:nuove', { detail: { nuove: 1 } }));
        await aspetta();
        assert.equal(primo.chiamate.length, 0);

        const senzaPermesso = desktop({ permesso: 'denied' });
        const secondo = server();
        await collegaNotificheSistema({ finestra: senzaPermesso.pagina, leggi: secondo.leggi, centro: { area: 'opt' } });
        senzaPermesso.documento.dispatchEvent(new CustomEvent('notifiche:nuove', { detail: { nuove: 1 } }));
        await aspetta();
        assert.equal(secondo.chiamate.length, 0);

        const molte = desktop();
        const terzo = server();
        await collegaNotificheSistema({ finestra: molte.pagina, leggi: terzo.leggi, centro: { area: 'opt' } });
        molte.documento.dispatchEvent(new CustomEvent('notifiche:nuove', { detail: { nuove: 40 } }));
        await aspetta();
        assert.match(terzo.chiamate[0].url, new RegExp(`dimensione=${MASSIMO_AVVISI_DESKTOP}$`));
    });

    test('nel browser e nell\'app iOS non succede nulla', async () => {
        const browser = finestra({ Notification: class {} });
        assert.equal(await collegaNotificheSistema({ finestra: browser, centro: { area: 'opt' } }), null);

        const iphone = finestra({ Capacitor: { getPlatform: () => 'ios', Plugins: {} } });
        assert.equal(await collegaNotificheSistema({ finestra: iphone, centro: { area: 'opt' } }), null);
    });
});
