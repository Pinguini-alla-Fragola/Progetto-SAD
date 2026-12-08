import { collegaOcchi } from './campo-password.js';
import { accediConPasskey, messaggioPasskey, passkeySupportate } from './passkey.js';

/**
 * Accesso: l'occhio mostra la password scritta, i profili dimostrativi compilano le credenziali, il pulsante segnala
 * l'invio in corso e, dove il browser le supporta, si accede anche con una passkey.
 */
export function avviaLogin(form = document.getElementById('formLogin')) {
    if (!form) return;
    const email = document.getElementById('email');
    const password = document.getElementById('password');
    const button = document.getElementById('btnLogin');
    const passkey = document.getElementById('btnPasskey');
    const esitoPasskey = document.getElementById('esito-passkey');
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
            await accediConPasskey();
            location.assign('/' + sezione);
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
