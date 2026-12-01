/** Offerte OPT lato organizzazione partner: dichiarazione delle misure offerte e loro modalità (#167). */
import { api, ErroreHttp } from './area-client.js';
import { leggiElenco } from './catalogo-condiviso.js';
import { renderList, listRow } from './list-view.js';
import { confermaOperazione } from './conferma.js';
import { el } from './dom.js';
import { mostraEsito, pulisciErroriForm } from './esiti-form.js';
import { mostraErroriForm, descrizioneModalita, risolviEtichettaMisura, risolviMisureSconosciute } from './offerte-comune.js';

export function initOfferteLatoOpt() {
    const optId = document.body?.dataset?.utente;
    const listaEl = document.getElementById('offerta-opt');
    const esitoLista = document.getElementById('offerta-opt-esito');
    const btnAggiorna = document.getElementById('offerta-opt-aggiorna');
    const form = document.getElementById('dichiara-offerta');
    const modelloCalendario = document.getElementById('anteprima-calendario-offerta');
    const vistaElenco = document.getElementById('offerta-opt-elenco');
    const vistaDisponibilita = document.getElementById('offerta-opt-disponibilita');
    const titoloDisponibilita = document.getElementById('offerta-opt-disponibilita-titolo');
    const contenutoDisponibilita = document.getElementById('offerta-opt-disponibilita-contenuto');
    if (!listaEl || !form || !optId) return;
    if (form.dataset?.offertaOptAttiva === 'true') return;
    if (form.dataset) form.dataset.offertaOptAttiva = 'true';

    const fieldset = form.querySelector('fieldset.campi-form');
    const selectMisura = form.elements.misuraId;
    const selectMod = form.elements.tramiteProfessionista;
    const submitBtn = form.querySelector('button[type="submit"]');
    const esitoForm = form.querySelector('.picus-esito');

    if (document.body?.dataset?.skeleton === 'true') {
        if (fieldset) fieldset.disabled = true;
        mostraEsito(esitoLista, 'Gestione dell’offerta non disponibile nel profilo skeleton.');
        mostraEsito(esitoForm, 'Gestione dell’offerta non disponibile nel profilo skeleton.');
        return;
    }

    let misureAttive = [];
    const mappaMisure = new Map();
    const mappaOfferte = new Map();
    let progressivo = 0;
    let invioFormInCorso = false;
    let misuraDisponibilita = null;

    const mostraDisponibilita = (id, titolo) => {
        misuraDisponibilita = id;
        titoloDisponibilita.textContent = `Disponibilità · ${titolo}`;
        contenutoDisponibilita.replaceChildren(modelloCalendario.content.cloneNode(true));
        vistaElenco.hidden = true;
        vistaDisponibilita.hidden = false;
        titoloDisponibilita.focus();
    };

    const tornaAllElenco = (ripristinaFocus = vistaDisponibilita.contains(document.activeElement)) => {
        const pulsante = [...listaEl.querySelectorAll('button[data-disponibilita-offerta]')]
            .find(btn => btn.dataset.disponibilitaOfferta === misuraDisponibilita && !btn.closest('.record').hidden);
        misuraDisponibilita = null;
        vistaDisponibilita.hidden = true;
        vistaElenco.hidden = false;
        contenutoDisponibilita.replaceChildren();
        if (ripristinaFocus) (pulsante ?? document.getElementById('offerta-opt-titolo'))?.focus();
    };

    document.getElementById('offerta-opt-indietro')?.addEventListener('click', () => tornaAllElenco(true));
    contenutoDisponibilita?.addEventListener('submit', event => event.preventDefault());

    const sincronizzaModalitaForm = () => {
        if (!selectMisura || !selectMod) return;
        const corrente = mappaOfferte.get(String(selectMisura.value));
        if (corrente) {
            selectMod.value = String(Boolean(corrente.tramiteProfessionista));
            selectMod.dispatchEvent?.(new Event('scelte:aggiorna'));
        }
    };

    const popolaSelectMisure = () => {
        if (!selectMisura) return;
        const precedente = String(selectMisura.value || '');
        const attiveOrdinate = [...misureAttive].sort((a, b) =>
            String(a.dati.codice).localeCompare(String(b.dati.codice), 'it', { sensitivity: 'base' })
            || a.id - b.id
        );
        if (attiveOrdinate.length === 0) {
            selectMisura.replaceChildren(new Option('Nessuna misura attiva disponibile in catalogo', ''));
            selectMisura.disabled = true;
            if (submitBtn) submitBtn.disabled = true;
            return;
        }
        const opzioni = attiveOrdinate.map(m => {
            const giaDichiarata = mappaOfferte.has(String(m.id));
            const label = `${m.dati.codice} · ${m.dati.nome}` + (giaDichiarata ? ' (già dichiarata)' : '');
            return new Option(label, String(m.id));
        });
        selectMisura.replaceChildren(...opzioni);
        selectMisura.disabled = false;
        if (precedente && attiveOrdinate.some(m => String(m.id) === precedente)) {
            selectMisura.value = precedente;
        }
        if (submitBtn) submitBtn.disabled = false;
        sincronizzaModalitaForm();
    };

    const costruisciRigaOfferta = offerta => {
        const id = String(offerta.misuraId);
        const info = risolviEtichettaMisura(id, mappaMisure);
        const nodo = el('article', null, 'record');
        nodo.dataset.misuraId = id;

        const heading = el('div', null, 'record-heading');
        const identita = el('div');
        identita.className = 'misura-identita';
        const stato = el('span', info.attiva ? 'Attiva' : 'Disattivata', 'status-label');
        stato.dataset.attiva = String(Boolean(info.attiva));
        const descModalita = descrizioneModalita(offerta.tramiteProfessionista);
        identita.append(el('strong', info.nome), stato);

        const modalita = el('div', null, 'modalita-scelta');
        modalita.setAttribute('role', 'group');
        modalita.setAttribute('aria-label', `Erogazione di ${info.titolo}`);
        const azioni = el('div', null, 'picus-actions');
        const esitoRiga = el('p', '', 'picus-esito');
        esitoRiga.setAttribute('role', 'status');

        let occupata = false;
        const toggleAzioni = disabled => {
            occupata = disabled;
            for (const b of heading.querySelectorAll('button')) b.disabled = disabled;
        };

        if (info.attiva) {
            if (modelloCalendario?.content && vistaDisponibilita) {
                const disponibilita = el('button', 'Disponibilità', 'btn btn-secondary btn-sm');
                disponibilita.type = 'button';
                disponibilita.dataset.disponibilitaOfferta = id;
                disponibilita.setAttribute('aria-label', `Disponibilità per ${info.titolo}`);
                disponibilita.setAttribute('aria-controls', vistaDisponibilita.id);
                disponibilita.addEventListener('click', () => mostraDisponibilita(id, info.titolo));
                azioni.append(disponibilita);
            }
            const prossimoValore = !offerta.tramiteProfessionista;
            const btnDiretta = el('button', 'Diretta', 'modalita-voce');
            const btnEsterna = el('button', 'Professionista esterno', 'modalita-voce');
            for (const [btn, attiva] of [[btnDiretta, !offerta.tramiteProfessionista], [btnEsterna, offerta.tramiteProfessionista]]) {
                btn.type = 'button';
                btn.setAttribute('aria-pressed', String(Boolean(attiva)));
            }
            const btnCambia = prossimoValore ? btnEsterna : btnDiretta;
            modalita.append(btnDiretta, btnEsterna);
            btnCambia.addEventListener('click', async () => {
                if (occupata) return;
                toggleAzioni(true);
                mostraEsito(esitoRiga, `Aggiornamento di ${info.titolo}…`);
                try {
                    await api(`/api/catalogo/offerte-opt/misure/${encodeURIComponent(id)}`, {
                        method: 'PUT',
                        body: { tramiteProfessionista: prossimoValore }
                    });
                    const msg = `${info.titolo}: ${descrizioneModalita(prossimoValore)}.`;
                    mostraEsito(esitoLista, msg);
                    await caricaStato({ preservaMessaggio: msg });
                } catch (causa) {
                    mostraEsito(esitoRiga, causa?.campi?.misuraId || causa?.message || 'Aggiornamento non riuscito.', {
                        errore: true,
                        mostraLogin: causa?.stato === 401
                    });
                    toggleAzioni(false);
                }
            });
        } else {
            modalita.append(el('span', descModalita));
        }

        const btnRitira = el('button', 'Ritira', 'btn btn-ghost btn-ghost-danger btn-sm');
        btnRitira.type = 'button';
        btnRitira.addEventListener('click', async () => {
            if (occupata) return;
            toggleAzioni(true);
            const confermata = await confermaOperazione({
                titolo: 'Ritirare questa misura dall’offerta?',
                richiesta: info.titolo,
                testo: 'La misura non risulterà più nell’offerta corrente per le nuove ricerche, conservando lo storico delle pratiche.',
                azione: 'Ritira misura',
                pericolo: true
            });
            if (!confermata) {
                toggleAzioni(false);
                btnRitira.focus();
                return;
            }
            mostraEsito(esitoRiga, `Ritiro di ${info.titolo} in corso…`);
            try {
                await api(`/api/catalogo/offerte-opt/misure/${encodeURIComponent(id)}`, {
                    method: 'DELETE'
                });
                const msg = `${info.titolo} ritirata dall’offerta.`;
                mostraEsito(esitoLista, msg);
                await caricaStato({ preservaMessaggio: msg });
            } catch (causa) {
                mostraEsito(esitoRiga, causa?.message || 'Impossibile ritirare la misura.', {
                    errore: true,
                    mostraLogin: causa?.stato === 401
                });
                toggleAzioni(false);
            }
        });
        azioni.append(btnRitira);

        heading.classList.add('offerta-riga');
        heading.append(el('span', info.codice, 'misura-codice'), identita, modalita, azioni);
        nodo.append(heading, esitoRiga);
        return listRow(nodo, {
            text: `${info.titolo} ${descModalita} ${info.attiva ? 'Attiva' : 'Disattivata'}`,
            filters: { modalita: offerta.tramiteProfessionista ? 'PROFESSIONISTA' : 'DIRETTA' },
            data: offerta
        });
    };

    const renderOfferte = () => {
        const righe = [...mappaOfferte.values()]
            .sort((a, b) => a.misuraId - b.misuraId)
            .map(costruisciRigaOfferta);
        renderList(listaEl, righe, {
            searchLabel: 'Cerca misura dichiarata',
            placeholder: 'Codice o denominazione',
            countLabels: ['misura dichiarata', 'misure dichiarate'],
            filters: [{
                key: 'modalita',
                label: 'Erogazione',
                labels: {
                    DIRETTA: 'Diretta',
                    PROFESSIONISTA: 'Tramite professionista'
                }
            }],
            empty: 'Nessuna misura dichiarata nell’offerta corrente. Usa «Dichiara misure» per aggiungere una misura attiva.'
        });
        if (misuraDisponibilita) {
            const info = risolviEtichettaMisura(misuraDisponibilita, mappaMisure);
            if (mappaOfferte.has(misuraDisponibilita) && info.attiva) titoloDisponibilita.textContent = `Disponibilità · ${info.titolo}`;
            else tornaAllElenco();
        }
    };

    const caricaStato = async ({ preservaMessaggio = '' } = {}) => {
        const richiesta = ++progressivo;
        if (btnAggiorna) btnAggiorna.disabled = true;
        listaEl.setAttribute('aria-busy', 'true');
        if (!preservaMessaggio) mostraEsito(esitoLista, 'Caricamento dell’offerta in corso…');
        try {
            const [attiveRes, offertaRes] = await Promise.all([
                leggiElenco('/api/catalogo/misure'),
                api(`/api/catalogo/offerte-opt/${encodeURIComponent(optId)}`)
            ]);
            if (richiesta !== progressivo) return;

            misureAttive = Array.isArray(attiveRes) ? attiveRes : [];
            mappaMisure.clear();
            for (const m of misureAttive) mappaMisure.set(String(m.id), m);

            const offerte = Array.isArray(offertaRes) ? offertaRes : [];
            await risolviMisureSconosciute(offerte, mappaMisure);
            if (richiesta !== progressivo) return;

            mappaOfferte.clear();
            for (const voce of offerte) mappaOfferte.set(String(voce.misuraId), voce);

            renderOfferte();
            popolaSelectMisure();
            if (fieldset) fieldset.disabled = false;
            mostraEsito(esitoLista, preservaMessaggio);
        } catch (causa) {
            if (richiesta !== progressivo) return;
            mostraEsito(esitoLista, causa?.message || 'Impossibile caricare l’offerta corrente.', {
                errore: true,
                mostraLogin: causa?.stato === 401
            });
        } finally {
            if (richiesta === progressivo) {
                listaEl.setAttribute('aria-busy', 'false');
                if (btnAggiorna) btnAggiorna.disabled = false;
            }
        }
    };

    selectMisura?.addEventListener('change', () => {
        pulisciErroriForm(form);
        mostraEsito(esitoForm, '');
        sincronizzaModalitaForm();
    });

    btnAggiorna?.addEventListener('click', () => caricaStato());
    document.querySelector('.area-nav a[href="#offerta"]')?.addEventListener('click', () => caricaStato());
    document.getElementById('offerta-tab-attuale')?.addEventListener('click', () => caricaStato());

    form.addEventListener('submit', async event => {
        event.preventDefault();
        if (invioFormInCorso) return;

        pulisciErroriForm(form);
        mostraEsito(esitoForm, '');

        const misuraVal = String(selectMisura?.value || '').trim();
        if (!misuraVal) {
            mostraErroriForm(form, { misuraId: 'Seleziona una misura attiva da dichiarare.' });
            return;
        }
        const tramiteProfessionista = selectMod?.value === 'true';
        const info = risolviEtichettaMisura(misuraVal, mappaMisure);

        invioFormInCorso = true;
        if (submitBtn) submitBtn.disabled = true;
        mostraEsito(esitoForm, `Salvataggio di ${info.titolo} in corso…`);

        try {
            await api(`/api/catalogo/offerte-opt/misure/${encodeURIComponent(misuraVal)}`, {
                method: 'PUT',
                body: { tramiteProfessionista }
            });
            const conferma = `Offerta salvata per ${info.titolo} (${descrizioneModalita(tramiteProfessionista)}).`;
            mostraEsito(esitoForm, conferma);
            await caricaStato({ preservaMessaggio: conferma });
        } catch (causa) {
            mostraEsito(esitoForm, causa?.message || 'Impossibile salvare l’offerta.', {
                errore: true,
                mostraLogin: causa?.stato === 401
            });
            mostraErroriForm(form, causa?.campi);
            if (causa instanceof ErroreHttp && causa.stato === 400 && causa.campi?.misuraId) {
                await caricaStato({ preservaMessaggio: '' });
            }
        } finally {
            invioFormInCorso = false;
            if (submitBtn && selectMisura && !selectMisura.disabled) submitBtn.disabled = false;
        }
    });

    return caricaStato();
}
