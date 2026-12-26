$ErrorActionPreference = "Stop"

$RootDir = (Resolve-Path (Join-Path $PSScriptRoot "..\..")).Path
$KeysDir = Join-Path $RootDir "infrastructure\keys"
New-Item -ItemType Directory -Force -Path $KeysDir | Out-Null

$PrivateKeyPath = Join-Path $KeysDir "private.pem"
$PublicKeyPath  = Join-Path $KeysDir "public.pem"

if ((Test-Path $PrivateKeyPath) -and (Test-Path $PublicKeyPath)) {
    Write-Host "[BookFlow] RSA key pair already exists in $KeysDir"
} else {
    Write-Host "[BookFlow] Generating 2048-bit RSA key pair (PKCS#8 private + X.509 public)..."
    $GitOpenSsl = "C:\Program Files\Git\usr\bin\openssl.exe"
    $OpenSslCmd = Get-Command openssl -ErrorAction SilentlyContinue

    if ($OpenSslCmd) {
        & $OpenSslCmd.Source genpkey -algorithm RSA -out $PrivateKeyPath -pkeyopt rsa_keygen_bits:2048
        & $OpenSslCmd.Source rsa -pubout -in $PrivateKeyPath -out $PublicKeyPath
    } elseif (Test-Path $GitOpenSsl) {
        & $GitOpenSsl genpkey -algorithm RSA -out $PrivateKeyPath -pkeyopt rsa_keygen_bits:2048
        & $GitOpenSsl rsa -pubout -in $PrivateKeyPath -out $PublicKeyPath
    } else {
        # Fallback using Java 21 standard library (zero external dependencies)
        $TempJava = Join-Path ([System.IO.Path]::GetTempPath()) "RsaPemGen.java"
        @"
import java.nio.file.*;
import java.security.*;
import java.util.Base64;
public class RsaPemGen {
    public static void main(String[] args) throws Exception {
        KeyPairGenerator kpg = KeyPairGenerator.getInstance("RSA");
        kpg.initialize(2048);
        KeyPair kp = kpg.generateKeyPair();
        Base64.Encoder enc = Base64.getMimeEncoder(64, "\n".getBytes());
        String priv = "-----BEGIN PRIVATE KEY-----\n" + enc.encodeToString(kp.getPrivate().getEncoded()) + "\n-----END PRIVATE KEY-----\n";
        String pub  = "-----BEGIN PUBLIC KEY-----\n"  + enc.encodeToString(kp.getPublic().getEncoded())  + "\n-----END PUBLIC KEY-----\n";
        Files.writeString(Path.of(args[0]), priv);
        Files.writeString(Path.of(args[1]), pub);
    }
}
"@ | Set-Content -Path $TempJava -Encoding UTF8
        & java $TempJava $PrivateKeyPath $PublicKeyPath
        Remove-Item -Force $TempJava -ErrorAction SilentlyContinue
    }
    Write-Host "[BookFlow] Generated $PrivateKeyPath and $PublicKeyPath"
}

$EnvFile = Join-Path $RootDir ".env"
$EnvExample = Join-Path $RootDir ".env.example"
if (-not (Test-Path $EnvFile)) {
    $Content = Get-Content $EnvExample -Raw
    $PgRootPwd = [Guid]::NewGuid().ToString("N")
    $AuthPwd   = [Guid]::NewGuid().ToString("N")
    $LibPwd    = [Guid]::NewGuid().ToString("N")
    $RedisPwd  = [Guid]::NewGuid().ToString("N")
    $Content = $Content.Replace("change_me_postgres_root_pwd", $PgRootPwd)
    $Content = $Content.Replace("change_me_auth_db_pwd", $AuthPwd)
    $Content = $Content.Replace("change_me_library_db_pwd", $LibPwd)
    $Content = $Content.Replace("change_me_redis_pwd", $RedisPwd)
    [System.IO.File]::WriteAllText($EnvFile, $Content, (New-Object System.Text.UTF8Encoding($false)))
    Write-Host "[BookFlow] Generated local .env with randomized development credentials (gitignored)."
}
