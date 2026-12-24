/**
 * Lien entre le Google Sheet et l'appli Rameur.
 * 1. Dans le Sheet : Extensions > Apps Script, colle ce fichier, enregistre.
 * 2. Exécute la fonction « installer » et accepte les autorisations.
 * 3. Déployer > Nouveau déploiement > Application Web, exécuter en tant que « Moi », accès « Tout le monde ».
 * 4. Recharge le Sheet : menu Rameur > Code de liaison, et colle l'adresse du déploiement.
 */
const PROGRAMME = ['Séance', 'Phase', 'Durée (s)', 'Cadence min', 'Cadence max', 'Consigne'];
const SEANCES = ['Id', 'Date', 'Séance', 'Durée (s)', 'Coups', 'Distance (m)', 'Calories (kcal)',
  'Cadence moyenne', 'Temps dans la cible (%)'];
const PHASES = ['Id séance', 'N°', 'Phase', 'Durée (s)', 'Cadence min', 'Cadence max', 'Cadence moyenne',
  'Temps dans la cible (%)', 'Coups'];
const AIDE = [
  ['Mode d\'emploi pour Muse'],
  ['Pour préparer une séance : remplace toutes les lignes de l\'onglet Programme, sous les titres. Une ligne par phase, dans l\'ordre.'],
  ['Colonne Séance : le nom de la séance, identique sur chaque ligne.'],
  ['Colonne Phase : par exemple Échauffement, Bloc central, Sprint, Repos, Retour au calme. Pour des sprints répétés, écris une ligne par sprint et une ligne par repos.'],
  ['Colonne Durée (s) : en secondes, nombre entier. 3 minutes = 180.'],
  ['Colonnes Cadence min et Cadence max : en coups par minute. Laisse les deux vides pour un repos.'],
  ['Colonne Consigne : une phrase courte, affichée pendant la phase.'],
  ['Après la séance, l\'appli ajoute une ligne dans Séances et une ligne par phase dans Phases. L\'Id relie les deux.'],
  ['Ne modifie jamais les onglets Séances et Phases : lis-les seulement.']
];

function installer() {
  const f = SpreadsheetApp.getActive();
  onglet_(f, 'Programme', PROGRAMME);
  onglet_(f, 'Séances', SEANCES);
  onglet_(f, 'Phases', PHASES);
  const aide = f.getSheetByName('Mode d\'emploi') || f.insertSheet('Mode d\'emploi');
  aide.clear();
  aide.getRange(1, 1, AIDE.length, 1).setValues(AIDE);
  const programme = f.getSheetByName('Programme');
  if (programme.getLastRow() < 2) {
    programme.getRange(2, 1, 3, PROGRAMME.length).setValues([
      ['Première séance', 'Échauffement', 180, 18, 20, 'Facile, respiration calme.'],
      ['Première séance', 'Bloc central', 780, 20, 22, 'Pousse avec les jambes.'],
      ['Première séance', 'Retour au calme', 120, 16, 18, 'Relâche les épaules.']
    ]);
  }
  const p = PropertiesService.getScriptProperties();
  if (!p.getProperty('cle')) p.setProperty('cle', Utilities.getUuid().replace(/-/g, ''));
}

function onglet_(f, nom, titres) {
  const o = f.getSheetByName(nom) || f.insertSheet(nom);
  o.getRange(1, 1, 1, titres.length).setValues([titres]).setFontWeight('bold');
  o.setFrozenRows(1);
}

function onOpen() {
  SpreadsheetApp.getUi().createMenu('Rameur').addItem('Code de liaison', 'codeDeLiaison').addToUi();
}

function codeDeLiaison() {
  const ui = SpreadsheetApp.getUi();
  const r = ui.prompt('Code de liaison', 'Colle l\'adresse du déploiement (elle finit par /exec) :', ui.ButtonSet.OK_CANCEL);
  if (r.getSelectedButton() !== ui.Button.OK) return;
  const adresse = r.getResponseText().trim();
  if (!/^https:\/\/script\.google\.com\/\S+\/exec$/.test(adresse)) {
    ui.alert('Cette adresse ne finit pas par /exec.');
    return;
  }
  ui.alert('Copie ce code dans l\'appli', adresse + '#' + PropertiesService.getScriptProperties().getProperty('cle'), ui.ButtonSet.OK);
}

/** L'appli envoie tout en POST, clé comprise, pour ne rien laisser dans les adresses. */
function doPost(e) {
  let r;
  try {
    const d = JSON.parse(e.postData.contents);
    const cle = PropertiesService.getScriptProperties().getProperty('cle');
    if (!cle || d.cle !== cle) r = { erreur: 'cle-refusee' };
    else if (d.action === 'programme') r = lireProgramme_();
    else if (d.action === 'seance') r = ajouterSeance_(d.seance);
    else r = { erreur: 'action inconnue' };
  } catch (err) {
    r = { erreur: String(err && err.message || err) };
  }
  return ContentService.createTextOutput(JSON.stringify(r)).setMimeType(ContentService.MimeType.JSON);
}

function lireProgramme_() {
  const o = SpreadsheetApp.getActive().getSheetByName('Programme');
  const lignes = o.getLastRow() < 2 ? [] : o.getRange(2, 1, o.getLastRow() - 1, PROGRAMME.length).getValues();
  const phases = [], ignorees = [];
  let titre = '';
  lignes.forEach(function (l, i) {
    if (l.every(function (x) { return x === ''; })) return;
    const duree = Math.round(Number(l[2]));
    let min = l[3] === '' ? 0 : Math.round(Number(l[3]));
    let max = l[4] === '' ? 0 : Math.round(Number(l[4]));
    if (!min) min = max;
    if (!max) max = min;
    if (min > max) { const x = min; min = max; max = x; }
    // Une ligne illisible est signalée à l'appli plutôt que devinée.
    if (!(duree >= 5 && duree <= 7200) || isNaN(min) || isNaN(max) || min < 0 || max > 60) { ignorees.push(i + 2); return; }
    titre = titre || String(l[0]);
    phases.push({ nom: String(l[1]) || 'Phase ' + (phases.length + 1), duree_s: duree, cadence_min: min, cadence_max: max, consigne: String(l[5]) });
  });
  return { titre: titre || 'Séance de Muse', phases: phases, ignorees: ignorees };
}

function ajouterSeance_(s) {
  if (!s || !/^[0-9a-f-]{36}$/.test(s.id)) throw new Error('séance invalide');
  const verrou = LockService.getScriptLock();
  verrou.waitLock(20000);
  try {
    const f = SpreadsheetApp.getActive(), o = f.getSheetByName('Séances'), n = o.getLastRow();
    // Si l'appli renvoie une séance déjà reçue, on ne l'ajoute pas deux fois.
    if (n > 1 && o.getRange(2, 1, n - 1, 1).getValues().some(function (l) { return l[0] === s.id; })) return { ok: true, deja: true };
    o.getRange(n + 1, 1, 1, SEANCES.length).setValues([[s.id, new Date(s.debut), texte_(s.titre), s.duree, s.coups,
      s.metres, s.kcal, s.cadence, vide_(s.cible)]]);
    if (s.phases.length) {
      const p = f.getSheetByName('Phases');
      p.getRange(p.getLastRow() + 1, 1, s.phases.length, PHASES.length).setValues(s.phases.map(function (x, i) {
        return [s.id, i + 1, texte_(x.nom), x.duree, x.cadence_min || '', x.cadence_max || '', vide_(x.moyenne), vide_(x.cible), x.coups];
      }));
    }
    return { ok: true };
  } finally {
    verrou.releaseLock();
  }
}

function vide_(x) { return x === null || x === undefined ? '' : x; }

/** Empêche un texte commençant par = d'être pris pour une formule. */
function texte_(x) { const t = String(x); return /^[=+\-@]/.test(t) ? '\'' + t : t; }
