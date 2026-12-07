"""Glue between the Vanish app (Kotlin) and the f*ck_data_brokers tool, which ships inside the app unchanged
as the package `fdbtool`. Every function takes the app's data folder, the mail app password and an optional
mail server, and returns JSON: {"ok": ...} or {"error": "..."}. The password only lives in the environment
for the length of one call."""

import json
import os
import re
import ssl
import traceback

from fdbtool import fuck_data_brokers as fdb


def _certs():
    # Use Android's own trusted certificates if Python has no CA file of its own.
    paths = ssl.get_default_verify_paths()
    if paths.cafile or os.environ.get('SSL_CERT_FILE') or os.environ.get('SSL_CERT_DIR'):
        return
    for folder in ('/apex/com.android.conscrypt/cacerts', '/system/etc/security/cacerts'):
        if os.path.isdir(folder):
            os.environ['SSL_CERT_DIR'] = folder
            return


def _run(home, password, smtp_host, work):
    os.environ['FDB_HOME'] = home
    os.environ.pop('FDB_SMTP_PASS', None)
    os.environ.pop('FDB_SMTP_HOST', None)
    if password:
        password = password.strip()
        if re.fullmatch(r'[A-Za-z]{4}( [A-Za-z]{4}){3}', password):  # an app password as Google and Apple show it
            password = password.replace(' ', '')
        os.environ['FDB_SMTP_PASS'] = password
    if smtp_host:
        os.environ['FDB_SMTP_HOST'] = smtp_host
        os.environ['FDB_IMAP_HOST'] = smtp_host.replace('smtp', 'imap', 1)
    else:
        os.environ.pop('FDB_IMAP_HOST', None)
    _certs()
    os.environ.pop('FDB_SMTP_USER', None)
    try:
        profile = fdb.load().get('profile') or {}
        if login_for(profile.get('email')) != profile.get('email'):
            os.environ['FDB_SMTP_USER'] = login_for(profile['email'])  # the tool's own mail reading uses this too
    except Exception:
        pass
    try:
        return json.dumps({'ok': work()}, default=str, ensure_ascii=False)
    except fdb.Oops as problem:
        return json.dumps({'error': str(problem)})
    except Exception as problem:
        return json.dumps({'error': type(problem).__name__ + ': ' + str(problem)[:300], 'trace': traceback.format_exc()[-2000:]})
    finally:
        os.environ.pop('FDB_SMTP_PASS', None)


# ---------------------------------------------------------------- sending mail
# The tool sends over port 587 with STARTTLS. Some networks cut that connection off without a word, which shows
# up as "Connection unexpectedly closed". Gmail, Outlook, Yahoo and iCloud also take mail over port 465 with TLS
# from the first byte, so when 587 is cut off we try that before giving up, and say which step failed.

import smtplib
import socket
import time

PROVIDER_PASSWORD_HELP = {
    'smtp.gmail.com': 'Gmail wants an app password (16 letters from myaccount.google.com/apppasswords, with 2-Step Verification on), not your normal password.',
    'smtp-mail.outlook.com': 'Outlook wants an app password from account.microsoft.com/security, with two-step verification on.',
    'smtp.mail.yahoo.com': 'Yahoo wants an app password from Account security > Generate app password.',
    'smtp.mail.me.com': 'iCloud wants an app-specific password from account.apple.com > Sign-In and Security.',
}


def login_for(address):
    """The name to sign in with. Gmail, Outlook, Yahoo and iCloud deliver you+anything@ to you, but only take
    the plain address as a sign-in name; Gmail hangs up on the "+" form instead of saying so."""
    address = str(address or '').strip()
    local, _, domain = address.rpartition('@')
    if domain.lower() in fdb.FREE_MAIL and '+' in local:
        return local.split('+', 1)[0] + '@' + domain
    return address


def _login_name(profile):
    return os.environ.get('FDB_SMTP_USER') or login_for(profile['email'])


def _clean_password(host, password):
    # Google and Apple show app passwords in groups of four; the spaces are not part of them.
    if host in ('smtp.gmail.com', 'smtp.mail.me.com'):
        return password.replace(' ', '')
    return password


def _open_smtp(profile, password, log=None):
    """A logged-in connection to the person's own mail server, trying 587 then 465."""
    host = fdb.smtp_host(profile)
    if not host:
        raise fdb.Oops(fdb.SMTP_HELP)
    password = _clean_password(host, password or os.environ.get('FDB_SMTP_PASS') or '')
    if not password:
        raise fdb.Oops('No email app password is saved. Add one in Settings.')
    note = log.append if log is not None else (lambda line: None)
    tries = [('587 with STARTTLS', lambda: _starttls(host)), ('465 with TLS', lambda: smtplib.SMTP_SSL(host, 465, local_hostname='localhost', timeout=60, context=ssl.create_default_context()))]
    cut_off, at_sign_in = [], []
    for label, connect in tries:
        try:
            server = connect()
            note('Connected to ' + host + ' on port ' + label + '.')
        except (smtplib.SMTPServerDisconnected, ConnectionError, socket.timeout, TimeoutError, OSError) as problem:
            if isinstance(problem, socket.gaierror):
                raise fdb.Oops('Could not find the mail server ' + host + '. Check your internet connection, and the mail server in Settings if you set one.')
            note('Port ' + label + ': ' + (type(problem).__name__ + ' ' + str(problem)).strip()[:160])
            cut_off.append(label)
            continue
        try:
            server.login(_login_name(profile), password)
            note('Signed in as ' + _login_name(profile) + '.')
            return server
        except smtplib.SMTPAuthenticationError as problem:
            server.close()
            raise fdb.Oops('Your mail server turned the password down (' + str(problem.smtp_error[:120], 'utf-8', 'replace') + '). ' + PROVIDER_PASSWORD_HELP.get(host, 'It wants an app password, not your normal one.') + ' Also check the email address in Settings: ' + _login_name(profile) + '.')
        except smtplib.SMTPServerDisconnected as problem:
            server.close()
            note('Port ' + label + ': hung up during sign-in.')
            at_sign_in.append(label)
    if at_sign_in:
        raise fdb.Oops('Your mail server let Vanish connect, then hung up when it signed in. Gmail does that when the password is wrong. '
                       + PROVIDER_PASSWORD_HELP.get(host, 'It wants an app password, not your normal one.')
                       + ' Make a new one while signed in as ' + _login_name(profile) + ', paste it in Settings and save.')
    raise fdb.Oops('Your mail server hung up before Vanish could sign in (tried ' + ' and '.join(cut_off) + '). '
                   'This usually means the network is blocking outgoing mail: try again on Wi-Fi, or on mobile data if you were on Wi-Fi. '
                   'Also check the email address in Settings (' + _login_name(profile) + ') and that the mail server field is empty unless your provider needs it.')


def _starttls(host):
    server = smtplib.SMTP(host, 587, local_hostname='localhost', timeout=60)
    server.starttls(context=ssl.create_default_context())
    return server


def _smtp_send(profile, items, password=None, sent=lambda item: None):
    """Same job as the tool's smtp_send, with the fallback above."""
    server = _open_smtp(profile, password)
    try:
        for number, item in enumerate(items):
            if number:
                time.sleep(2)
            server.send_message(fdb.make_email(profile, item['to'], item['subject'], item['body']))
            sent(item)
    finally:
        try:
            server.quit()
        except Exception:
            server.close()


fdb.smtp_send = _smtp_send


def mail_test(home, password, smtp_host):
    """Settings > Test email: sign in to send and to read, step by step, sending nothing."""
    def work():
        state = fdb.load()
        profile = fdb.need_profile(state)
        log = []
        ok = True
        try:
            _open_smtp(profile, password, log).quit()
            log.append('Sending works.')
        except fdb.Oops as problem:
            ok = False
            log.append('Sending: ' + str(problem))
        try:
            host = fdb.imap_host(profile)
            import imaplib
            with imaplib.IMAP4_SSL(host, ssl_context=ssl.create_default_context(), timeout=60) as box:
                box.login(_login_name(profile), _clean_password(fdb.smtp_host(profile), password or ''))
                log.append('Reading replies works (' + host + ').')
        except Exception as problem:
            ok = False
            text = str(problem)
            if 'AUTHENTICATIONFAILED' in text or 'Invalid credentials' in text:
                log.append('Reading replies: your mailbox turned the password down. ' + PROVIDER_PASSWORD_HELP.get(fdb.smtp_host(profile), 'It wants an app password, not your normal one.'))
            else:
                log.append('Reading replies: ' + (type(problem).__name__ + ' ' + text).strip()[:200])
        return {'ok': ok, 'steps': log}
    return _run(home, password, smtp_host, work)


# ---------------------------------------------------------------- copies of your data
# Before a broker deletes, Vanish asks for a copy of what it holds (the "right to know" or "right of access").
# New letters carry the request; letters written but not sent get it added; brokers already written to get a
# separate copy request under the same reference, so their answer is matched to the right broker.

import email
import email.policy
import imaplib

ACCESS_TEXT = {
    'ccpa': 'Before you delete it, under sections 1798.100 and 1798.110 of the California Consumer Privacy Act I request a copy of the specific pieces of personal information you hold about me, in a portable and readily usable format, together with the categories of sources it came from, the purposes for which you use it, and the categories of third parties to whom you sold, shared or disclosed it.',
    'us_other': 'Before you delete it, I request confirmation of whether you hold personal information about me and a copy of it in a portable format, as the privacy laws of many states provide, together with where you obtained it and to whom you have sold or disclosed it.',
    'pipeda': 'Before you destroy it, under Principle 4.9 of PIPEDA I request access to the personal information you hold about me, an account of its use, and a list of the organizations to which it has been disclosed.',
    'quebec': 'Before you delete it, under section 27 of the Act respecting the protection of personal information in the private sector, I request access to and a copy of the personal information you hold about me.',
    'gdpr': 'Before you erase it, under Article 15 of the General Data Protection Regulation I request a copy of the personal data you hold about me with the information listed in Article 15(1), including its source and recipients, and under Article 20 in a structured, commonly used and machine-readable format.',
    'uk_gdpr': 'Before you erase it, under Article 15 of the UK General Data Protection Regulation I request a copy of the personal data you hold about me with the information listed in Article 15(1), including its source and recipients, and under Article 20 in a structured, commonly used and machine-readable format.',
    'lgpd': 'Before you eliminate it, under Article 18, items I and II, and Article 19 of the LGPD, I request confirmation that you process my personal data and access to it, in a complete declaration stating its origin, the criteria used and the purpose of the processing.',
    'policy': 'Before you delete it, I ask for a copy of the personal information you hold about me and where you obtained it.',
}
ACCESS_MARK = 'Please send that copy to this address first.'
ACCESS_TAIL = ACCESS_MARK + ' If you will not provide a copy, delete the information anyway: do not keep it in order to answer this request.'
COPY_STATES = ('sent', 'acknowledged', 'answered')
MAX_FILE = 25 * 1024 * 1024
DATA_WORDS = re.compile(r'\b(?:download|copy of|your (?:personal )?(?:data|information)|access request|right to know|data report|portal)\b', re.I)


def _prefs():
    try:
        return json.loads((fdb.home() / 'vanish_prefs.json').read_text(encoding='utf-8'))
    except Exception:
        return {}


def _ask_copy():
    return _prefs().get('ask_copy', True) is not False


def _access_paragraph(law):
    return ACCESS_TEXT.get(law, ACCESS_TEXT['policy']) + ' ' + ACCESS_TAIL


_first_letter = fdb.first_letter


def _first_letter_with_copy(profile, broker, law, ref, everything=None):
    subject, body = _first_letter(profile, broker, law, ref, everything)
    if _ask_copy() and fdb.LAW_TEXT[law] in body:
        body = body.replace(fdb.LAW_TEXT[law], fdb.LAW_TEXT[law] + '\n\n' + _access_paragraph(law), 1)
    return subject, body


fdb.first_letter = _first_letter_with_copy


def copy_letter(profile, broker, request):
    law = request['law']
    subject = 'Request for a copy of my personal information from ' + profile['name'] + ' [' + request['ref'] + ']'
    body = '\n\n'.join([
        'To the privacy contact at ' + broker['name'] + ',',
        'On ' + fdb.day(request['sent_at']) + ' I asked you to delete the personal information you hold about me (reference ' + request['ref'] + ').',
        _access_paragraph(law),
        'Details, provided only so that you can locate my records:\n' + '\n'.join(fdb.details(profile)),
        'If you have already deleted everything, please say so and confirm the date.',
        'Reference ' + request['ref'] + '.',
        profile['name'],
    ])
    return subject, body


def _prepare_copies(state):
    """Add the copy request to letters not yet sent, and queue one for brokers already written to. Each request
    is asked once: request['copy'] goes 'asked', then 'received'."""
    if not _ask_copy() or not state.get('profile'):
        return 0
    profile, queued = state['profile'], 0
    for request in state['requests'].values():
        if request.get('copy') or request.get('via') == 'form':
            continue
        broker = state['brokers'].get(request['broker'])
        if not broker or not broker.get('email'):
            continue
        if request['state'] == 'draft':
            if ACCESS_MARK not in request['body'] and fdb.LAW_TEXT[request['law']] in request['body']:
                request['body'] = request['body'].replace(fdb.LAW_TEXT[request['law']], fdb.LAW_TEXT[request['law']] + '\n\n' + _access_paragraph(request['law']), 1)
                request['draft'] = fdb.write_draft(profile, broker['email'], request['subject'], request['body'], request['ref'], 'request')
            if ACCESS_MARK in request['body']:
                request['copy'] = 'asked'
        elif request['state'] in COPY_STATES and request['sent_at']:
            subject, body = copy_letter(profile, broker, request)
            fdb.queue(state, profile, broker, request['ref'], 'copy-request', subject, body)
            request['copy'] = 'asked'
            fdb.log(request, 'Copy request written.')
            queued += 1
    return queued


def _safe_name(name):
    name = os.path.basename(str(name or '').replace('\\', '/'))
    name = re.sub(r'[^A-Za-z0-9._ -]+', '_', name).strip(' .') or 'attachment'
    return name[-120:]


def _same_domain(sender, broker_email):
    a, b = sender.rsplit('@', 1)[-1].lower(), str(broker_email).rsplit('@', 1)[-1].lower()
    return bool(b) and (a == b or a.endswith('.' + b) or b.endswith('.' + a))


def _collect_copies(state, connect=imaplib.IMAP4_SSL):
    """Save what brokers send back: attachments go to copies/<ref>/ on the phone, and links in a reply about your
    data are listed (never opened). Only mail from the broker's own domain, under one of your references."""
    profile = fdb.need_profile(state)
    asked = {ref: r for ref, r in state['requests'].items() if r.get('copy') and r['sent_at'] and r['state'] != 'draft'}
    if not asked:
        return 0
    seen, found = set(state.get('copies_seen', [])), 0
    folder = fdb.home() / 'copies'
    with connect(fdb.imap_host(profile), ssl_context=ssl.create_default_context(), timeout=60) as box:
        box.login(_login_name(profile), os.environ.get('FDB_SMTP_PASS') or '')
        box.select('INBOX', readonly=True)
        for ref, request in asked.items():
            broker = state['brokers'].get(request['broker'], {})
            for number in (box.search(None, 'SUBJECT', '"' + ref + '"')[1][0] or b'').split():
                message = email.message_from_bytes(box.fetch(number, '(BODY.PEEK[])')[1][0][1], policy=email.policy.default)
                ident, sender = str(message['Message-ID'] or number), fdb.clean_email(message['From'])
                if ident in seen or not _same_domain(sender, broker.get('email', '')):
                    continue
                seen.add(ident)
                files = []
                for part in message.iter_attachments():
                    data = part.get_payload(decode=True) or b''
                    if not data or len(data) > MAX_FILE:
                        continue
                    target = folder / ref / _safe_name(part.get_filename())
                    target.parent.mkdir(parents=True, exist_ok=True)
                    stem, n = target, 1
                    while target.exists():
                        target = stem.with_name(stem.stem + '-' + str(n) + stem.suffix)
                        n += 1
                    target.write_bytes(data)
                    files.append({'name': target.name, 'path': str(target), 'size': len(data), 'type': part.get_content_type()})
                part = message.get_body(('plain', 'html'))
                text = part.get_content() if part else ''
                links = []
                if DATA_WORDS.search(text or ''):
                    for url in re.findall(r'https://[^\s<>"\')\]]+', text):
                        url = url.rstrip('.,;')
                        if url not in links and 'unsubscribe' not in url.lower():
                            links.append(url)
                    links = links[:6]
                if files or links:
                    state.setdefault('copies', {}).setdefault(ref, []).append({
                        'date': str(message['Date'] or ''), 'from': sender, 'subject': str(message['Subject'] or '')[:200],
                        'files': files, 'links': links})
                    request['copy'] = 'received'
                    fdb.log(request, 'Copy of your data received: ' + (str(len(files)) + ' file(s)' if files else 'a link to it') + '.')
                    found += 1
    state['copies_seen'] = sorted(seen)
    return found


_inbox = fdb.inbox


def _inbox_and_copies(state, password=None, connect=imaplib.IMAP4_SSL):
    out = _inbox(state, password, connect)
    try:
        n = _collect_copies(state, connect)
        if n:
            out.append({'ref': '', 'broker': '', 'kind': 'copies', 'answer': None, 'meaning': str(n) + ' copy/copies of your data saved.'})
    except Exception as problem:
        out.append({'ref': '', 'broker': '', 'kind': 'copies', 'answer': None, 'meaning': 'Copies were not checked: ' + str(problem)[:120]})
    return out


fdb.inbox = _inbox_and_copies


def tool(home, password, smtp_host, name, args_json):
    """Any of the tool's own commands (fdb_setup, fdb_mark_sent, fdb_read_reply, ...)."""
    return _run(home, password, smtp_host, lambda: fdb.call_tool(name, json.loads(args_json or '{}')))


def auto(home, password, smtp_host, limit, send, read):
    """The weekly routine: refresh the list, write, read replies, chase, send."""
    def work():
        state = fdb.load()
        queued = _prepare_copies(state)
        fdb.save(state)
        done = fdb.routine(state, int(limit), bool(send), bool(read))
        _prepare_copies(state)  # letters written during this run already carry the request; this marks them
        fdb.save(state)
        done['copy_requests_written'] = queued
        done['copies_received'] = sum(1 for r in state['requests'].values() if r.get('copy') == 'received')
        return done
    return _run(home, password, smtp_host, work)


def _companies(state):
    found = fdb.read_more()
    place = (state.get('profile') or {}).get('place', '')
    by_broker = {}
    for request in state['requests'].values():
        by_broker[request['broker']] = request
    out = []
    for key, b in sorted(found.items(), key=lambda item: item[1]['name'].lower()):
        if not key.startswith('app-') or (place and place not in b.get('only', fdb.PLACES)):
            continue
        request = by_broker.get(key)
        out.append({'key': key, 'name': b['name'], 'email': b.get('email', ''), 'privacy_page': fdb.form_url(b),
                    'export_url': b.get('export_url', ''), 'delete_url': b.get('delete_url', ''),
                    'ref': request['ref'] if request else '', 'state': request['state'] if request else ''})
    return out


def companies(home):
    """Big companies and platforms, with their pages and whether a letter already went to them."""
    return _run(home, '', '', lambda: _companies(fdb.load()))


def company_letter(home, key, everything):
    """Write the deletion letter for one company. It goes out with the next run."""
    def work():
        state = fdb.load()
        fdb.need_profile(state)
        found = fdb.read_more()
        if key not in found:
            raise fdb.Oops('That company is not on the list.')
        if not found[key].get('email'):
            raise fdb.Oops(found[key]['name'] + ' publishes no privacy email address. Use their privacy page instead.')
        fdb.take(state, {key: found[key]})
        only_this = dict(state)
        only_this['brokers'] = {key: state['brokers'][key]}  # requests stay the same dict, so the letter lands in state
        made = fdb.prepare(only_this, 1, found[key]['name'], everything=bool(everything))
        if not made:
            raise fdb.Oops('A letter to ' + found[key]['name'] + ' already exists.')
        fdb.save(state)
        return {'ref': made[0]['ref'], 'subject': made[0]['subject']}
    return _run(home, '', '', work)


def places():
    return json.dumps({'ok': [[key, label] for key, (label, _law) in fdb.PLACES.items()]})
