import { collegaOcchi } from './campo-password.js';
import { accediConPasskey, messaggioPasskey, passkeySupportate } from './passkey.js';

/**
 * Accesso: l'occhio mostra la password scritta, i profili dimostrativi compilano le credenziali e il pulsante
 * segnala l'invio in corso. «Resta connesso su questo dispositivo» vale sia per il modulo sia per la passkey.
 */
export function avviaLogin(form = document.getElementById('formLogin')) {
    if (!form) return;
    const email = document.getElementById('email');
    const password = document.getElementById('password');
    const button = document.getElementById('btnLogin');
    const passkey = document.getElementById('btnPasskey');
    const esitoPasskey = document.getElementById('esito-passkey');
    const restaConnesso = document.getElementById('restaConnesso');
    collegaOcchi();

    for (const profilo of document.querySelectorAll('.demo-pill-btn[data-email]')) {
        profilo.addEventListener('click', () => {
            email.value = profilo.dataset.email;
            const passwordDemo = profilo.closest('.demo-selector')?.dataset.password;
            if (passwordDemo) {
                password.value = passwordDemo;
            }
            password.focus();
        });
    }

    // Il link di un avviso email apre una sezione della dashboard (#comunicazioni): l'azione del modulo la conserva,
    // così dopo l'accesso il browser la riapre.
    const sezione = /^#[a-z-]+$/.test(location.hash) ? location.hash : '';
    if (sezione) form.action = form.getAttribute('action') + sezione;

    form.addEventListener('submit', () => {
        button.disabled = true;
        button.textContent = 'Accesso in corso…';
    });

    // Accesso con passkey (#317): se non è utilizzabile restano password e recupero, sempre visibili.
    const mostraEsitoPasskey = (testo, errore = false) => {
        esitoPasskey.textContent = testo;
        esitoPasskey.classList.toggle('picus-errore', errore);
    };

    if (passkey && !passkeySupportate()) {
        passkey.disabled = true;
        mostraEsitoPasskey('Questo browser non supporta le passkey: accedi con email e password.');
    }
    passkey?.addEventListener('click', async () => {
        passkey.disabled = true;
        mostraEsitoPasskey('Conferma con il dispositivo…');
        try {
            location.assign(paginaDopoAccesso(await accediConPasskey(restaConnesso?.checked === true), sezione));
        } catch (causa) {
            mostraEsitoPasskey(messaggioPasskey(causa), causa?.name !== 'NotAllowedError');
            passkey.disabled = false;
        }
    });

    window.addEventListener('pageshow', () => {
        button.disabled = false;
        button.textContent = 'Accedi';
        if (passkey) passkey.disabled = !passkeySupportate();
    });

    document.getElementById('esito-recupero')?.focus();
}

/**
 * Pagina da aprire dopo l'accesso con passkey: quella che il server indica, se è di PICUS (per esempio la
 * comunicazione del link di un avviso email), altrimenti la dashboard; con la sezione del link, se c'era. Restituisce
 * l'indirizzo assoluto dell'URL già controllato, perché un percorso normalizzato che comincia con due barre, passato da
 * solo a location.assign, indicherebbe un altro host.
 */
export function paginaDopoAccesso(destinazione, sezione = '', origine = location.origin) {
    let pagina = new URL('/', origine);
    if (typeof destinazione === 'string' && destinazione.startsWith('/')) {
        try {
            const url = new URL(destinazione, origine);
            if (url.origin === origine) pagina = url;
        } catch {
            // Indirizzo illeggibile: resta la dashboard.
        }
    }
    pagina.hash = sezione;
    return pagina.href;
}
