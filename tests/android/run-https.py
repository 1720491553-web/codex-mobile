"""Optional integration: temporary per-run lab CA, real loopback Caddy/TLS, no OS trust changes."""
import ipaddress, datetime, os, subprocess as sp, tempfile, sys
from pathlib import Path
from cryptography import x509
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import ec
from cryptography.x509.oid import NameOID, ExtendedKeyUsageOID

root=Path(__file__).resolve().parents[2]
if len(sys.argv)!=2 or not sys.argv[1].startswith('emulator-'): raise SystemExit('Pass an emulator serial')
exe=Path(os.environ['CADDY_BIN']).resolve(strict=True)
with tempfile.TemporaryDirectory(prefix='codex-remote-https-') as tmp:
    folder=Path(tmp)
    now=datetime.datetime.now(datetime.timezone.utc)
    ca=ec.generate_private_key(ec.SECP256R1())
    leaf=ec.generate_private_key(ec.SECP256R1())
    issuer=x509.Name([x509.NameAttribute(NameOID.COMMON_NAME,'Codex Remote local lab CA')])
    def issue(name,key,authority):
        b=(x509.CertificateBuilder().subject_name(name).issuer_name(issuer).public_key(key.public_key())
           .serial_number(x509.random_serial_number()).not_valid_before(now-datetime.timedelta(days=1))
           .not_valid_after(now+datetime.timedelta(days=1)).add_extension(x509.BasicConstraints(ca=authority,path_length=None),critical=True))
        if not authority:
            b=b.add_extension(x509.SubjectAlternativeName([x509.IPAddress(ipaddress.ip_address('127.0.0.1'))]),critical=False)
            b=b.add_extension(x509.ExtendedKeyUsage([ExtendedKeyUsageOID.SERVER_AUTH]),critical=False)
        return b.sign(ca,hashes.SHA256()).public_bytes(serialization.Encoding.PEM)
    (folder/'root.crt').write_bytes(issue(issuer,ca,True))
    (folder/'server.crt').write_bytes(issue(x509.Name([x509.NameAttribute(NameOID.COMMON_NAME,'127.0.0.1')]),leaf,False))
    (folder/'server.key').write_bytes(leaf.private_bytes(serialization.Encoding.PEM,serialization.PrivateFormat.PKCS8,serialization.NoEncryption()))
    env=dict(os.environ,PYTHON=sys.executable,CADDY_BIN=str(exe),CODEX_LAB_HTTPS=tmp,NODE_EXTRA_CA_CERTS=str(folder/'root.crt'))
    sp.run(['node',root/'tests/android/run-transport.js',sys.argv[1]],cwd=root,env=env,check=True)
