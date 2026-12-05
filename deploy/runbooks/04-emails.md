# H4 : faire partir les e-mails de Kupanga par Brevo

Aujourd'hui, **aucun e-mail ne part** : `SMTP_USERNAME` et `SMTP_PASSWORD` sont vides sur le serveur. Les e-mails
attendent dans la file de l'API (confirmation d'inscription, mot de passe oublié, invitations à signer). H4 branche
l'API sur le relais SMTP de **Brevo** (gratuit, 300 e-mails par jour, sans carte bancaire) et prouve aux boîtes de
réception que ces e-mails viennent bien de `kupanga-immo.com` (SPF, DKIM, DMARC). Comptez 45 minutes, plus
l'attente de la vérification du domaine par Brevo (quelques minutes, parfois une heure).

Les blocs `powershell` se tapent **sur le PC**, les blocs `bash` **sur le serveur** (fenêtre
`ssh -i $HOME\.ssh\kupanga_ovh ubuntu@57.129.123.198`). Le reste se fait dans **Brevo**, **Cloudflare**, **Gmail**.

| Sens | Qui s'en charge | Changé par H4 ? |
|---|---|---|
| E-mails envoyés **par l'application** (`noreply@kupanga-immo.com`) | Brevo | **oui** |
| E-mails reçus sur `contact@`, `admin@`, `dmarc@`… | redirections OVHcloud vers votre Gmail (MX d'OVHcloud) | non, à ne pas toucher |

**Secrets** : la clé SMTP de Brevo ne va que dans `/opt/kupanga/.env.prod` sur le serveur et dans votre
gestionnaire de mots de passe. Ne me l'envoyez jamais, ne la mettez dans aucun fichier du dépôt.

## Partie A : Brevo

### 1. Créer le compte Brevo

Sur **brevo.com** → **Sign up free** (inscription gratuite) :

- adresse : **`admin@kupanga-immo.com`** (elle arrive dans votre Gmail par la redirection) ;
- mot de passe propre à Brevo, rangé dans votre gestionnaire de mots de passe ;
- profil demandé à l'inscription : entreprise **Kupanga**, site **https://kupanga-immo.com**, usage « e-mails
  transactionnels » ; Brevo peut demander un numéro de téléphone (code par SMS) ; **aucune carte bancaire** n'est
  nécessaire, choisissez l'offre **Free** si une offre est proposée.

Activez ensuite la double authentification : menu du compte (en haut à droite) → **Security** (ou **Sécurité**) →
**Two-factor authentication**.

### 2. Authentifier le domaine `kupanga-immo.com`

Brevo → menu du compte → **Senders, Domains & Dedicated IPs** (Expéditeurs, domaines et IP dédiées) → onglet
**Domains** → **Add a domain** → `kupanga-immo.com`.

Brevo propose de « s'authentifier automatiquement » avec Cloudflare : **choisissez l'authentification manuelle**
(« Authenticate the domain yourself » ou équivalent). L'automatique peut ajouter un deuxième enregistrement SPF, ce
qui casse SPF (un seul est permis par domaine).

Brevo affiche alors une liste d'enregistrements DNS, en général :

| Rôle | Type | Nom | Valeur |
|---|---|---|---|
| Preuve de propriété | TXT | `kupanga-immo.com` (ou `@`) | `brevo-code:…` |
| Signature DKIM (1) | CNAME | `brevo1._domainkey` | `b1.kupanga-immo-com.dkim.brevo.com` |
| Signature DKIM (2) | CNAME | `brevo2._domainkey` | `b2.kupanga-immo-com.dkim.brevo.com` |
| DMARC | TXT | `_dmarc` | `v=DMARC1; p=none; rua=mailto:rua@dmarc.brevo.com` |

Les valeurs exactes sont celles **affichées par Brevo** : recopiez-les, pas celles de ce tableau. Si Brevo donne la
signature DKIM sous la forme d'un TXT `mail._domainkey` (`k=rsa; p=…`), recopiez ce TXT à la place des deux CNAME.
**Laissez cette page de Brevo ouverte** pour l'étape 3.

### 3. Recopier les enregistrements dans Cloudflare

Cloudflare → `kupanga-immo.com` → **DNS → Records** → **Add record**, une fois par ligne de Brevo :

- **Name** : selon la ligne de Brevo (Cloudflare ajoute lui-même `.kupanga-immo.com` à la fin) :

  | Ligne de Brevo | Type | Name à taper dans Cloudflare |
  |---|---|---|
  | Code Brevo | TXT | `@` |
  | DKIM 1 | CNAME | `brevo1._domainkey` |
  | DKIM 2 | CNAME | `brevo2._domainkey` |
  | DMARC | TXT | `_dmarc` |

  Si Brevo affiche un nom complet comme `brevo1._domainkey.kupanga-immo.com`, vous pouvez aussi le coller tel quel :
  Cloudflare le raccourcit tout seul ;
- **Content** (ou **Target** pour un CNAME) : dans Brevo, bouton **Copier** à côté de **Contenu** de la même ligne,
  puis collez. Ce texte est propre à votre compte, je ne peux pas le deviner. Il ressemble à :

  | Ligne | Content |
  |---|---|
  | Code Brevo | `brevo-code:` suivi d'une suite de lettres et de chiffres |
  | DKIM 1 | `b1.kupanga-immo-com.dkim.brevo.com` |
  | DKIM 2 | `b2.kupanga-immo-com.dkim.brevo.com` |
  | DMARC | `v=DMARC1; p=none; rua=mailto:rua@dmarc.brevo.com` |

  Si le texte copié commence et finit par des guillemets `"`, retirez-les ;
- pour les **CNAME** : **Proxy status** sur **DNS only** (nuage **gris**). C'est le piège principal : avec le nuage
  orange, Cloudflare masque l'enregistrement et la signature DKIM n'est jamais trouvée ;
- **TTL** : Auto.

**SPF** : **ne le modifiez pas** si Brevo ne le demande pas (c'est le cas aujourd'hui : Brevo ne liste que les 4
lignes ci-dessus). Le SPF d'OVHcloud (`v=spf1 include:mx.ovh.com -all`) reste tel quel. Brevo envoie avec sa propre
adresse de retour, dont le SPF est le sien ; c'est la signature DKIM sur `kupanga-immo.com` qui fait passer DMARC.
Si un jour Brevo affiche une ligne SPF, **modifiez** l'enregistrement existant (un seul SPF par domaine) au lieu d'en
créer un second.

Ne touchez ni aux **MX** d'OVHcloud (`mx1`, `mx2`, `mx3.mail.ovh.net`), ni à **Email → Email Routing** de
Cloudflare (il remplacerait les MX et couperait vos redirections).

**Contrôle depuis le PC** (5 minutes après) :

```powershell
nslookup -type=TXT kupanga-immo.com 1.1.1.1
nslookup -type=TXT _dmarc.kupanga-immo.com 1.1.1.1
nslookup -type=CNAME brevo1._domainkey.kupanga-immo.com 1.1.1.1
nslookup -type=CNAME brevo2._domainkey.kupanga-immo.com 1.1.1.1
```

Attendu : **une seule** ligne `v=spf1 …` (celle d'OVHcloud), la ligne `brevo-code:…`, la ligne
`v=DMARC1; …`, et pour chaque `_domainkey` un `canonical name = …dkim.brevo.com`. Ces sorties sont publiques : vous
pouvez me les envoyer.

Revenez dans Brevo → **Domains** → `kupanga-immo.com` → **Authenticate this domain** (ou **Verify**). Attendu : les
lignes passent au vert et le domaine affiche **Authenticated**. Si Brevo dit encore « non trouvé », attendez 15
minutes et recommencez (jusqu'à une heure).

### 4. Déclarer l'expéditeur et créer la clé SMTP

**Expéditeur** : Brevo → **Senders, Domains & Dedicated IPs** → onglet **Senders** → **Add sender** :

- **From name** : `Kupanga` ;
- **From email** : `noreply@kupanga-immo.com`.

Le domaine étant authentifié, l'expéditeur est en général validé tout de suite. Si Brevo envoie un code de
confirmation, il arrive dans votre Gmail (redirection `noreply@`).

**Clé SMTP** : Brevo → menu du compte → **SMTP & API** → onglet **SMTP**.

- Notez le **Login** affiché (de la forme `xxxxxx@smtp-brevo.com`) : c'est `SMTP_USERNAME`.
- **Generate a new SMTP key** → nom `kupanga-prod` → **Generate**. La clé (`xsmtpsib-…`) n'est montrée qu'**une
  seule fois** : rangez-la tout de suite dans votre gestionnaire de mots de passe. C'est `SMTP_PASSWORD`.

Attention : la clé **SMTP** n'est pas une clé **API** (onglet voisin, `xkeysib-…`). Il faut la clé SMTP.

Si cet écran indique que l'envoi n'est pas encore activé pour le compte (« account under review », « activate your
SMTP »), suivez le lien de Brevo ou écrivez à leur support pour activer les e-mails transactionnels : c'est fréquent
pour un compte neuf et cela prend en général moins d'un jour.

## Partie B : serveur

### 5. Renseigner la clé SMTP

```bash
sudo nano /opt/kupanga/.env.prod
```

Dans la section `# E-mails`, complétez les deux lignes vides (aucun espace autour de `=`, pas de guillemets) :

```
SMTP_USERNAME=le-login-de-brevo@smtp-brevo.com
SMTP_PASSWORD=la-cle-smtp-de-brevo
```

Laissez `SMTP_HOST=smtp-relay.brevo.com`, `SMTP_PORT=587`, `EMAIL_EXPEDITEUR=noreply@kupanga-immo.com` et
`EMAIL_REPONDRE_A=contact@kupanga-immo.com`. Enregistrez (**Ctrl+O**, **Entrée**), quittez (**Ctrl+X**).

**Contrôle** (n'affiche que les noms des variables remplies, jamais leur valeur) :

```bash
sudo sed -i 's/\r$//' /opt/kupanga/.env.prod
sudo grep -E '^(SMTP_[A-Z]+|EMAIL_[A-Z_]+)=.' /opt/kupanga/.env.prod | cut -d= -f1
sudo stat -c '%a %U:%G' /opt/kupanga/.env.prod
```

Attendu : `SMTP_HOST`, `SMTP_PORT`, `SMTP_USERNAME`, `SMTP_PASSWORD`, `EMAIL_EXPEDITEUR`, `EMAIL_NOM_EXPEDITEUR`,
`EMAIL_REPONDRE_A`, puis `640 root:deploiement` (droits inchangés).

### 6. Redémarrer l'API avec ces réglages

Même image, nouvelles variables : Docker recrée seulement le conteneur de l'API (environ 1 minute de coupure de
l'API, le front reste en ligne).

```bash
cd /opt/kupanga/deploy
sudo docker compose -f docker-compose-prod.yml --env-file ../.env.prod --env-file ../versions.env up -d api
sleep 90
sudo docker ps --filter name=kupanga-api --format '{{.Names}} {{.Status}}'
sudo docker logs --since 5m kupanga-api 2>&1 | grep -iE 'smtp|tls' | tail -n 5
```

Attendu :

- `kupanga-api Up … (healthy)` (si `(health: starting)`, relancez la commande `docker ps` une minute plus tard) ;
- `Serveur SMTP joignable (smtp-relay.brevo.com:587)`.

| Si vous voyez | Cause | Que faire |
|---|---|---|
| `Serveur SMTP injoignable ou identifiants refusés … AuthenticationFailedException` | login ou clé SMTP faux (clé API à la place de la clé SMTP, espace en trop) | étape 5, puis étape 6 |
| `… MailConnectException` ou délai dépassé | port 587 sortant bloqué | `nc -vz smtp-relay.brevo.com 587` doit répondre `succeeded` ; sinon m'envoyer la sortie |
| un e-mail de Brevo « connexion depuis une IP inconnue » | option **Authorised IPs** active chez Brevo | Brevo → **Security → Authorised IPs** → autoriser `57.129.123.198` |
| l'API ne redevient pas `healthy` | autre erreur au démarrage | `sudo docker logs --since 5m kupanga-api 2>&1 \| tail -n 40`, relire (aucun secret n'y figure) et me l'envoyer |

Les e-mails restés en file depuis la mise en ligne partent maintenant ; ceux dont le lien a expiré passent en
« périmé » et ne partent pas (normal).

## Partie C : vérifier

### 7. Une vraie inscription

Sur **https://kupanga-immo.com** → **Créer un compte**, avec une adresse **Gmail personnelle** (pas une adresse
`@kupanga-immo.com`, qui reviendrait par la redirection et fausserait le test).

Attendu en moins d'une minute dans cette boîte Gmail :

- l'e-mail de confirmation, **dans la boîte de réception** (pas dans Spam ni Promotions), de **Kupanga
  &lt;noreply@kupanga-immo.com&gt;** ;
- le lien ouvre `https://kupanga-immo.com/auth/verifier-email?…` et confirme le compte ; la connexion marche ensuite ;
- avant de cliquer, survolez le bouton (ou appui long sur téléphone) : l'adresse doit commencer directement par
  `https://kupanga-immo.com/`. Si elle passe par un domaine de Brevo (`…brevo…`, `…sendibt…`, `r.…`), le suivi des
  clics de Brevo réécrit nos liens et fait transiter le jeton de confirmation par Brevo : dites-le-moi, on le coupera ;
- en cliquant sur **Répondre**, le destinataire proposé est `contact@kupanga-immo.com`.

Dans Gmail, ouvrez l'e-mail → **⋮** (trois points) → **Afficher l'original**. En haut, attendu :

| Ligne | Attendu |
|---|---|
| SPF | `PASS` |
| DKIM | `'PASS' avec le domaine kupanga-immo.com` |
| DMARC | `'PASS'` |

Vous pouvez me recopier ces trois lignes (pas le reste de l'original, qui contient le lien de confirmation).

Puis testez **Mot de passe oublié** avec la même adresse : l'e-mail de réinitialisation doit arriver de la même façon.

### 8. Le score de délivrabilité

1. Ouvrez **https://www.mail-tester.com** et copiez l'adresse proposée (`test-…@srv1.mail-tester.com`).
2. Sur Kupanga, **Créer un compte** avec cette adresse (nom et mot de passe quelconques).
3. Sur mail-tester, attendez une minute puis **Then check your score**.

Attendu : **9/10 ou plus**. Envoyez-moi le score et les lignes en rouge ou en orange s'il y en a. (L'offre gratuite de
mail-tester permet 3 tests par jour.)

Ce compte de test reste « non confirmé » : supprimez-le ensuite dans le back-office (**Utilisateurs** → le compte
`…@srv1.mail-tester.com` → **Supprimer**).

Si vous avez une adresse Outlook ou Hotmail, une inscription de plus permet de vérifier que Microsoft classe aussi
l'e-mail en boîte de réception.

### 9. Le suivi côté back-office et Brevo

- **https://api.kupanga-immo.com/backoffice** → **E-mails** : les e-mails des étapes 7 et 8 en **ENVOYE**, aucun
  **ECHEC_DEFINITIF** ; le tableau de bord n'affiche plus d'e-mails en échec.
- **Brevo → Transactional → Logs** (ou **Statistics**) : les mêmes envois en **Delivered**.

## Plus tard

- **Dans deux semaines**, si aucun e-mail légitime n'a été refusé : durcir DMARC dans Cloudflare
  (`_dmarc`) en remplaçant `p=none` par `p=quarantine`. Les e-mails qui se feraient passer pour
  `kupanga-immo.com` sans venir de Brevo iront alors en spam. Je vous le rappellerai.
- **Quota** : 300 e-mails par jour avec l'offre gratuite de Brevo. Au-delà, les envois attendent dans la file de
  l'API et partent le lendemain (la file réessaie jusqu'à 46 heures). Largement suffisant pour le pilote.
- **Secours si Brevo bloque le compte** : Resend (gratuit, 100 e-mails par jour, sans carte). Il faut authentifier
  le domaine chez Resend (mêmes étapes 2 et 3, avec leurs enregistrements), puis changer seulement
  `SMTP_HOST=smtp.resend.com`, `SMTP_USERNAME=resend`, `SMTP_PASSWORD=<clé API de Resend>` dans `.env.prod` et
  refaire l'étape 6. Aucun changement de code.

## Liste finale

- [ ] Brevo : compte créé avec double authentification, domaine **Authenticated**, expéditeur `noreply@` validé.
- [ ] Cloudflare : `brevo-code`, DKIM en **DNS only**, DMARC `p=none`, SPF d'OVHcloud inchangé, MX
      d'OVHcloud intacts.
- [ ] Serveur : `Serveur SMTP joignable (smtp-relay.brevo.com:587)` et API `healthy`.
- [ ] Inscription réelle : e-mail en boîte de réception, SPF / DKIM / DMARC `PASS`, mot de passe oublié reçu.
- [ ] mail-tester : 9/10 ou plus ; compte de test supprimé.
- [ ] Back-office : e-mails **ENVOYE**, aucun échec.

Quand tout est coché, **H4 est terminée** : vous pouvez inviter les premiers testeurs à s'inscrire. Prochaine étape
**H5** (sauvegardes et restauration testée).
