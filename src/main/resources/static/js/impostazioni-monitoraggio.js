import { api } from './area-client.js';
import { confermaOperazione } from './conferma.js';
import { renderList } from './list-view.js';

function daIsoALocaleInput(isoString) {
    if (!isoString) return '';
    const d = new Date(isoString);
    if (Number.isNaN(d.getTime())) return '';
    const pad = n => String(n).padStart(2, '0');
    return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}T${pad(d.getHours())}:${pad(d.getMinutes())}`;
}

/** Collega i pannelli Categorie e Rettifiche delle Impostazioni Banco. */
export async function initImpostazioniMonitoraggioBanco() {
    const impostazioni = document.getElementById('impostazioni');
    const pannelloCategorie = document.getElementById('impostazioni-categorie');
    const pannelloRettifiche = document.getElementById('impostazioni-rettifiche');
    const formCorrezioni = document.getElementById('config-correzioni-opt');
    const esitoCorrezioni = document.getElementById('config-correzioni-esito');
    const selezioneTracciato = document.getElementById('tracciato-configurazione-categorie');
    const origineBozza = document.getElementById('origine-bozza-tracciato');
    const formBozza = document.getElementById('bozza-tm-opt');
    const esitoBozza = document.getElementById('bozza-tm-opt-esito');
    const vociBozzaBox = document.getElementById('voci-bozza-tm-opt');
    const btnAggiungiVoce = document.getElementById('aggiungi-voce-bozza-opt');
    const btnAnnullaModifica = document.getElementById('annulla-modifica-bozza-opt');
    const btnSalvaBozza = document.getElementById('salva-bozza-opt-btn');
    const formPubblica = document.getElementById('pubblica-tm-opt');
    const esitoPubblica = document.getElementById('pubblica-tm-opt-esito');
    const listaVersioniEl = document.getElementById('versioni-tm-opt-lista');
    const btnAggiornaVersioni = document.getElementById('aggiorna-versioni-tm-opt');

    if (!impostazioni || !pannelloCategorie || !pannelloRettifiche
            || !formCorrezioni?.elements || !formBozza?.elements || !vociBozzaBox
            || !formPubblica?.elements || !listaVersioniEl) return;

    let tracciato = selezioneTracciato?.value || 'TM-OPT-01';
    let versioniCaricate = [];
    let versioniPronte = false;
    let caricamentoCorrezioniAvviato = false;
    let progressivoElenco = 0;
    let progressivoModifica = 0;
    let revisioneBozza = null;
    let bozzaModificata = false;
    let mutazioneInCorso = false;

    const percorsoTracciato = () => '/api/monitoraggio/tracciati/' + encodeURIComponent(tracciato);

    const bloccaTracciato = bloccato => {
        mutazioneInCorso = bloccato;
        if (selezioneTracciato) selezioneTracciato.disabled = bloccato;
    };

    const segnalaModifica = () => {
        progressivoModifica++;
        bozzaModificata = true;
    };

    const caricaCorrezioni = async () => {
        try {
            const stato = await api('/api/monitoraggio/configurazione-opt');
            formCorrezioni.elements.correzioniAbilitate.checked = Boolean(stato?.correzioniAbilitate);
            formCorrezioni.elements.scadenzaCorrezioni.value = daIsoALocaleInput(stato?.scadenzaCorrezioni);
        } catch (err) {
            if (esitoCorrezioni) esitoCorrezioni.textContent = err.message;
        }
    };

    formCorrezioni.addEventListener('submit', async event => {
        event.preventDefault();
        const btn = formCorrezioni.querySelector('button[type="submit"]');
        if (esitoCorrezioni) esitoCorrezioni.textContent = '';
        if (btn) btn.disabled = true;
        try {
            const scadenzaLocale = formCorrezioni.elements.scadenzaCorrezioni.value;
            const scadenzaIso = scadenzaLocale ? new Date(scadenzaLocale).toISOString() : null;
            const salvato = await api('/api/monitoraggio/configurazione-opt', {
                method: 'PUT',
                body: {
                    correzioniAbilitate: Boolean(formCorrezioni.elements.correzioniAbilitate.checked),
                    scadenzaCorrezioni: scadenzaIso
                }
            });
            formCorrezioni.elements.correzioniAbilitate.checked = Boolean(salvato?.correzioniAbilitate);
            formCorrezioni.elements.scadenzaCorrezioni.value = daIsoALocaleInput(salvato?.scadenzaCorrezioni);
            const scadenzaTrascorsa = salvato?.correzioniAbilitate && salvato?.scadenzaCorrezioni
                && Date.parse(salvato.scadenzaCorrezioni) <= Date.now();
            if (esitoCorrezioni) {
                esitoCorrezioni.textContent = scadenzaTrascorsa
                    ? 'Regole aggiornate: attenzione, la scadenza indicata è già trascorsa e le correzioni verranno rifiutate.'
                    : 'Regole sulle correzioni OPT aggiornate.';
            }
        } catch (err) {
            if (esitoCorrezioni) esitoCorrezioni.textContent = err.message;
        } finally {
            if (btn) btn.disabled = false;
        }
    });

    const aggiornaRimozioneVociBozza = () => {
        if (!vociBozzaBox) return;
        const unica = vociBozzaBox.childElementCount <= 1;
        for (const btn of vociBozzaBox.querySelectorAll('.rimuovi-voce-bozza')) {
            btn.hidden = unica;
        }
    };

    const aggiungiRigaVoceBozza = (voce = {}) => {
        if (!vociBozzaBox) return;
        const riga = document.createElement('div');
        riga.className = 'count-row';

        const creaInputCampo = (titolo, name, val, placeholder = '') => {
            const label = document.createElement('label');
            label.className = 'campo';
            const span = document.createElement('span');
            span.textContent = titolo;
            const input = document.createElement('input');
            input.className = 'form-control';
            input.type = 'text';
            input.name = name;
            input.required = true;
            input.value = val || '';
            if (placeholder) input.placeholder = placeholder;
            label.append(span, input);
            return label;
        };

        const rimuovi = document.createElement('button');
        rimuovi.type = 'button';
        rimuovi.className = 'btn btn-secondary btn-sm rimuovi-voce-bozza';
        rimuovi.textContent = 'Rimuovi';
        rimuovi.addEventListener('click', () => {
            if (vociBozzaBox.childElementCount <= 1) return;
            segnalaModifica();
            riga.remove();
            aggiornaRimozioneVociBozza();
        });

        riga.append(
            creaInputCampo('Codice categoria', 'voceCodice', voce.codice, 'ES. MINORI_ACCOLTI'),
            creaInputCampo('Descrizione', 'voceDescrizione', voce.descrizione, 'Etichetta visibile'),
            creaInputCampo('Definizione operativa', 'voceDefinizione', voce.definizione || voce.descrizione, 'Criterio di conteggio'),
            rimuovi
        );
        vociBozzaBox.append(riga);
        aggiornaRimozioneVociBozza();
    };

    const mostraVoci = voci => {
        vociBozzaBox.replaceChildren();
        const ordinate = [...(voci || [])].sort((a, b) => (a.ordine ?? 0) - (b.ordine ?? 0));
        if (ordinate.length === 0) aggiungiRigaVoceBozza();
        for (const voce of ordinate) aggiungiRigaVoceBozza(voce);
    };

    const reimpostaFormBozza = () => {
        progressivoModifica++;
        revisioneBozza = null;
        bozzaModificata = false;
        formBozza.elements.versioneId.value = '';
        formBozza.elements.codiceVersione.value = '';
        formBozza.elements.codiceVersione.disabled = false;
        formBozza.elements.descrizioneVersione.value = '';
        const pubblicate = versioniCaricate.filter(v => v.stato === 'PUBBLICATA')
            .sort((a, b) => Date.parse(b.pubblicataIl) - Date.parse(a.pubblicataIl));
        const sorgente = pubblicate[0] ?? versioniCaricate.find(v => v.stato === 'LEGACY');
        mostraVoci(sorgente?.voci);
        if (origineBozza) {
            origineBozza.hidden = !sorgente?.voci?.length;
            origineBozza.textContent = sorgente?.voci?.length
                ? `Categorie precompilate dalla versione ${sorgente.codiceVersione}.` : '';
        }
        if (btnSalvaBozza) btnSalvaBozza.textContent = 'Salva bozza';
        if (btnAnnullaModifica) btnAnnullaModifica.hidden = true;
    };

    const caricaBozzaInForm = async versioneId => {
        if (mutazioneInCorso) return;
        const richiesta = ++progressivoModifica;
        if (esitoBozza) esitoBozza.textContent = '';
        try {
            const versione = await api(`${percorsoTracciato()}/versioni/${encodeURIComponent(versioneId)}`);
            if (richiesta !== progressivoModifica || mutazioneInCorso) return;
            if (versione.stato !== 'BOZZA') {
                if (esitoBozza) esitoBozza.textContent = 'La versione è già pubblicata. Aggiorna l’elenco.';
                return;
            }
            revisioneBozza = versione.versioneRecord;
            bozzaModificata = false;
            formBozza.elements.versioneId.value = versione.id;
            formBozza.elements.codiceVersione.value = versione.codiceVersione;
            formBozza.elements.codiceVersione.disabled = true;
            formBozza.elements.descrizioneVersione.value = versione.descrizione;
            mostraVoci(versione.voci);
            if (origineBozza) origineBozza.hidden = true;
            if (btnSalvaBozza) btnSalvaBozza.textContent = `Aggiorna bozza ${versione.codiceVersione}`;
            if (btnAnnullaModifica) btnAnnullaModifica.hidden = false;
            formBozza.scrollIntoView?.({ behavior: 'smooth', block: 'nearest' });
        } catch (err) {
            if (richiesta === progressivoModifica && esitoBozza) esitoBozza.textContent = err.message;
        }
    };

    reimpostaFormBozza();
    formBozza.addEventListener('input', segnalaModifica);
    btnAggiungiVoce?.addEventListener('click', () => {
        segnalaModifica();
        aggiungiRigaVoceBozza();
    });
    btnAnnullaModifica?.addEventListener('click', () => {
        if (esitoBozza) esitoBozza.textContent = '';
        reimpostaFormBozza();
    });

    const renderVersioni = versioni => {
        versioniCaricate = Array.isArray(versioni) ? versioni : [];

        const selPubblica = formPubblica.elements.versioneId;
        const selezionataPrima = selPubblica.value;
        const pubblicabili = versioniCaricate.filter(v => v.stato === 'BOZZA' || v.stato === 'PUBBLICATA');
        selPubblica.replaceChildren();
        if (pubblicabili.length === 0) {
            const opt = document.createElement('option');
            opt.value = '';
            opt.textContent = 'Nessuna bozza o versione pubblicabile';
            selPubblica.append(opt);
        } else {
            for (const v of pubblicabili) {
                const opt = document.createElement('option');
                opt.value = v.id;
                opt.textContent = `${v.codiceVersione} · ${v.descrizione} (${v.stato})`;
                selPubblica.append(opt);
            }
            if (selezionataPrima && pubblicabili.some(v => v.id === selezionataPrima)) {
                selPubblica.value = selezionataPrima;
            }
        }

        const articoli = versioniCaricate.map(v => {
            const art = document.createElement('article');
            art.className = 'account-row';

            const identity = document.createElement('div');
            identity.className = 'account-identity';
            const strong = document.createElement('strong');
            strong.textContent = `${v.codiceVersione} · ${v.descrizione}`;
            const meta = document.createElement('p');
            meta.className = 'picus-meta';
            const elencoCodici = (v.voci || []).map(voce => `${voce.codice} (${voce.descrizione})`).join(', ');
            meta.textContent = `Stato: ${v.stato} · Categorie: ${elencoCodici || 'nessuna'}`;
            identity.append(strong, meta);
            art.append(identity);

            if (v.stato === 'BOZZA') {
                const actions = document.createElement('div');
                actions.className = 'picus-actions';
                const editBtn = document.createElement('button');
                editBtn.type = 'button';
                editBtn.className = 'btn btn-secondary btn-sm';
                editBtn.textContent = 'Modifica bozza';
                editBtn.addEventListener('click', () => caricaBozzaInForm(v.id));
                actions.append(editBtn);
                art.append(actions);
            }
            return art;
        });

        renderList(listaVersioniEl, articoli, {
            columns: ['Versione', 'Azioni'],
            empty: 'Nessuna versione per il tracciato selezionato.'
        });
    };

    const caricaVersioni = async () => {
        const richiesta = ++progressivoElenco;
        try {
            const elenco = await api(percorsoTracciato() + '/versioni');
            if (richiesta !== progressivoElenco) return;
            renderVersioni(elenco);
            const primoCaricamento = !versioniPronte;
            versioniPronte = true;
            if (primoCaricamento && !bozzaModificata && !formBozza.elements.versioneId.value) {
                reimpostaFormBozza();
            }
        } catch (err) {
            if (richiesta === progressivoElenco && esitoBozza) esitoBozza.textContent = err.message;
        }
    };

    selezioneTracciato?.addEventListener('change', () => {
        tracciato = selezioneTracciato.value;
        versioniPronte = false;
        renderVersioni([]);
        reimpostaFormBozza();
        if (esitoBozza) esitoBozza.textContent = '';
        if (esitoPubblica) esitoPubblica.textContent = '';
        return caricaVersioni();
    });

    formBozza.addEventListener('submit', async event => {
        event.preventDefault();
        if (mutazioneInCorso) return;
        bloccaTracciato(true);
        progressivoModifica++;
        if (esitoBozza) esitoBozza.textContent = '';
        if (btnSalvaBozza) btnSalvaBozza.disabled = true;
        const fieldset = formBozza.querySelectorAll('fieldset');
        for (const campi of fieldset) campi.disabled = true;
        try {
            const versioneId = formBozza.elements.versioneId.value.trim();
            const descrizione = formBozza.elements.descrizioneVersione.value.trim();
            const voci = Array.from(vociBozzaBox.querySelectorAll('.count-row')).map((riga, ordine) => ({
                codice: riga.querySelector('input[name="voceCodice"]').value.trim(),
                descrizione: riga.querySelector('input[name="voceDescrizione"]').value.trim(),
                definizione: riga.querySelector('input[name="voceDefinizione"]').value.trim(),
                ordine
            }));
            if (versioneId) {
                await api(`${percorsoTracciato()}/bozze/${encodeURIComponent(versioneId)}`, {
                    method: 'PUT',
                    body: { versioneRecord: revisioneBozza, descrizione, voci }
                });
                if (esitoBozza) esitoBozza.textContent = 'Bozza aggiornata.';
            } else {
                const codiceVersione = formBozza.elements.codiceVersione.value.trim();
                await api(percorsoTracciato() + '/bozze', {
                    method: 'POST',
                    body: { codiceVersione, descrizione, voci }
                });
                if (esitoBozza) esitoBozza.textContent = 'Bozza creata.';
            }
            await caricaVersioni();
            reimpostaFormBozza();
        } catch (err) {
            const dettagli = Object.values(err.campi || {}).join(' ');
            if (esitoBozza) esitoBozza.textContent = dettagli ? `${err.message} ${dettagli}` : err.message;
        } finally {
            for (const campi of fieldset) campi.disabled = false;
            if (btnSalvaBozza) btnSalvaBozza.disabled = false;
            bloccaTracciato(false);
        }
    });

    formPubblica.addEventListener('submit', async event => {
        event.preventDefault();
        const btn = formPubblica.querySelector('button[type="submit"]');
        if (mutazioneInCorso || btn?.disabled) return;
        if (esitoPubblica) esitoPubblica.textContent = '';
        const versioneId = formPubblica.elements.versioneId.value;
        if (!versioneId) {
            if (esitoPubblica) esitoPubblica.textContent = 'Seleziona una versione da pubblicare.';
            return;
        }
        const anno = Number(formPubblica.elements.anno.value);
        const trimestre = Number(formPubblica.elements.trimestre.value);
        if (!Number.isInteger(anno) || !formPubblica.elements.anno.value || !Number.isInteger(trimestre) || trimestre < 1 || trimestre > 4) {
            if (esitoPubblica) esitoPubblica.textContent = 'Indica anno e trimestre di destinazione.';
            return;
        }
        if (btn) btn.disabled = true;
        bloccaTracciato(true);
        try {
            // La prima pubblicazione chiude il regime transitorio: i trimestri non configurati rifiutano gli invii (#246).
            const primaPubblicazione = !versioniCaricate.some(v => v.stato === 'PUBBLICATA');
            const codiceSelezionato = versioniCaricate.find(v => v.id === versioneId)?.codiceVersione ?? versioneId;
            const confermata = await confermaOperazione({
                titolo: primaPubblicazione
                    ? 'Confermare la prima pubblicazione di ' + tracciato + '?'
                    : 'Pubblicare la versione sul trimestre selezionato?',
                richiesta: `${codiceSelezionato} · ${trimestre}º trimestre ${anno}`,
                testo: primaPubblicazione
                    ? 'La pubblicazione è irreversibile. Con la prima versione pubblicata termina il regime transitorio: '
                        + 'i dati già registrati restano invariati, ma gli altri trimestri privi di configurazione '
                        + 'rifiuteranno nuovi invii finché non saranno configurati.'
                    : 'L’assegnazione della versione al trimestre è irreversibile e non potrà essere modificata dopo la pubblicazione.',
                azione: 'Pubblica versione'
            });
            if (!confermata) return;
            await api(`${percorsoTracciato()}/versioni/${encodeURIComponent(versioneId)}/pubblica`, {
                method: 'POST',
                body: { anno, trimestre }
            });
            if (esitoPubblica) esitoPubblica.textContent = `Versione pubblicata e assegnata al ${trimestre}º trimestre ${anno}.`;
            await caricaVersioni();
            if (formBozza.elements.versioneId.value === versioneId
                    || (!formBozza.elements.versioneId.value && !bozzaModificata)) {
                reimpostaFormBozza();
            }
        } catch (err) {
            if (esitoPubblica) esitoPubblica.textContent = err.message;
        } finally {
            if (btn) btn.disabled = false;
            bloccaTracciato(false);
        }
    });

    const caricaPannelloVisibile = () => {
        if (impostazioni.hidden) return;
        if (!pannelloCategorie.hidden && progressivoElenco === 0) return caricaVersioni();
        if (!pannelloRettifiche.hidden && !caricamentoCorrezioniAvviato) {
            caricamentoCorrezioniAvviato = true;
            return caricaCorrezioni();
        }
    };

    btnAggiornaVersioni?.addEventListener('click', caricaVersioni);
    if (typeof MutationObserver !== 'undefined') {
        const osservatore = new MutationObserver(caricaPannelloVisibile);
        for (const pannello of [impostazioni, pannelloCategorie, pannelloRettifiche]) {
            osservatore.observe(pannello, { attributes: true, attributeFilter: ['hidden'] });
        }
    }
    await caricaPannelloVisibile();
}
