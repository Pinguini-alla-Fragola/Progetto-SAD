import { api } from './area-client.js';
import { API_NOTIFICHE, indirizzoNotifica, titoloNotifica } from './centro-notifiche.js';
import { registraErrore } from './registro-errori.js';

/**
 * Notifiche di PICUS fuori dalla pagina, nelle app.
 *
 * <p>App Android: con il permesso dell'utente registra sul server il token di Firebase del telefono
 * ({@value API_DISPOSITIVO}), così le notifiche della campanella arrivano anche ad app chiusa. Il tocco su un avviso
 * apre la pagina della notifica e la segna come letta, come dalla campanella. Un'app costruita senza Firebase non
 * chiede nulla.</p>
 *
 * <p>App desktop: mentre la finestra è in secondo piano, una notifica nuova della campanella diventa un avviso del
 * sistema; il clic porta la finestra davanti sulla pagina della notifica.</p>
 *
 * <p>Nel browser non fa nulla: PICUS non chiede il permesso delle notifiche ai siti.</p>
 */
export const API_DISPOSITIVO = '/api/account/dispositivo/notifiche';

/** Avvisi del sistema al massimo per volta sul desktop: oltre, si legge la campanella. */
export const MASSIMO_AVVISI_DESKTOP = 3;

const DESKTOP = /PICUS-App\/\S+ \((Windows|macOS|Linux)\)/;

/** {@return il percorso di PICUS da aprire, oppure null se l'indirizzo porta fuori da PICUS} */
export function percorsoInterno(indirizzo, origine) {
    if (typeof indirizzo !== 'string' || !indirizzo.startsWith('/') || indirizzo.startsWith('//')) return null;
    try {
        const url = new URL(indirizzo, origine);
        return url.origin === new URL(origine).origin ? url.pathname + url.search + url.hash : null;
    } catch {
        return null;
    }
}

/**
 * Collega le notifiche del sistema dell'app in cui gira la pagina.
 *
 * @param {{finestra?: Window, leggi?: typeof api, centro?: {area: string} | null}} dipendenze finestra, chiamate al
 *     server e centro notifiche della pagina, sostituibili nei test
 * @returns {Promise<'android' | 'desktop' | null>} l'app collegata, o null nel browser
 */
export async function collegaNotificheSistema({ finestra = window, leggi = api, centro = null } = {}) {
    const capacitor = finestra.Capacitor;
    if (capacitor?.getPlatform?.() === 'android') {
        return (await collegaAndroid(capacitor.Plugins ?? {}, finestra, leggi)) ? 'android' : null;
    }
    if (centro && DESKTOP.test(finestra.navigator?.userAgent ?? '') && 'Notification' in finestra) {
        collegaDesktop(finestra, leggi, centro);
        return 'desktop';
    }
    return null;
}

async function collegaAndroid({ NotifichePicus: picus, PushNotifications: push }, finestra, leggi) {
    if (!picus || !push) return false;
    try {
        const { firebase } = await picus.stato();
        if (!firebase) return false;
        // Ogni pagina registra il token una volta: la registrazione è idempotente e così segue il dispositivo della
        // sessione attuale, anche dopo un'uscita e un nuovo accesso nella stessa WebView con lo stesso token.
        const registrato = { token: null };
        await push.addListener('registration', ({ value }) => registraToken(value, registrato, leggi));
        await push.addListener('registrationError', errore =>
            registraErrore('Notifiche del telefono non registrate', errore));
        await push.addListener('pushNotificationActionPerformed', azione =>
            apriNotifica(azione?.notification?.data ?? {}, finestra, leggi));
        let { receive } = await push.checkPermissions();
        if (receive === 'prompt' || receive === 'prompt-with-rationale') {
            ({ receive } = await push.requestPermissions());
        }
        if (receive !== 'granted') return true;
        await push.register();
        return true;
    } catch (causa) {
        registraErrore('Notifiche del telefono non disponibili', causa);
        return false;
    }
}

async function registraToken(token, registrato, leggi) {
    if (!token || registrato.token === token) return;
    try {
        await leggi(API_DISPOSITIVO, { method: 'PUT', body: { token } });
        registrato.token = token;
    } catch (causa) {
        registraErrore('Notifiche del telefono non registrate', causa);
    }
}

/** Il tocco su un avviso: la notifica si segna come letta, poi si apre la sua pagina. */
async function apriNotifica({ indirizzo, notifica }, finestra, leggi) {
    const percorso = percorsoInterno(indirizzo, finestra.location.origin);
    if (!percorso) return;
    if (typeof notifica === 'string' && /^[0-9a-f-]{36}$/i.test(notifica)) {
        try {
            await leggi(`${API_NOTIFICHE}/${encodeURIComponent(notifica)}/lettura`, { method: 'POST' });
        } catch (causa) {
            registraErrore('Notifica aperta dal telefono non segnata come letta', causa);
        }
    }
    finestra.location.assign(percorso);
}

function collegaDesktop(finestra, leggi, centro) {
    const mostrate = new Set();
    finestra.document.addEventListener('notifiche:nuove', evento => {
        const documento = finestra.document;
        if (!documento.hidden && documento.hasFocus()) return;
        if (finestra.Notification.permission !== 'granted') return;
        const quante = Math.min(evento.detail?.nuove ?? 1, MASSIMO_AVVISI_DESKTOP);
        void avvisaDesktop(quante, { finestra, leggi, centro, mostrate });
    });
}

async function avvisaDesktop(quante, { finestra, leggi, centro, mostrate }) {
    try {
        const parametri = new URLSearchParams({ nonLette: 'true', dimensione: String(quante) });
        const pagina = await leggi(`${API_NOTIFICHE}?${parametri}`, { automatica: true, condividi: false });
        for (const notifica of pagina?.elementi ?? []) {
            if (mostrate.has(notifica.id)) continue;
            mostrate.add(notifica.id);
            const avviso = new finestra.Notification(titoloNotifica(notifica), {
                body: 'Apri PICUS per i dettagli.', tag: notifica.id
            });
            avviso.onclick = () => {
                finestra.focus();
                void apriNotifica({ indirizzo: indirizzoNotifica(notifica, centro.area), notifica: notifica.id },
                    finestra, leggi);
            };
        }
    } catch (causa) {
        registraErrore('Avvisi del sistema non mostrati', causa);
    }
}
