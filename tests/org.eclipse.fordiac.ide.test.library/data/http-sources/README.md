# Local HTTPS test certificate

`localhost.p12` contains a self-signed certificate and private key used only by
`HttpLibraryDownloaderTest`. Its public test password is `test-password`. It is
not a deployment credential and must not be used outside the test server.

The certificate covers `localhost` and `127.0.0.1`. Generate the fixture with:

```sh
keytool -genkeypair -alias localhost -keyalg RSA -keysize 2048 \
  -storetype PKCS12 -keystore localhost.p12 \
  -storepass test-password -keypass test-password \
  -dname "CN=localhost" -ext "SAN=dns:localhost,ip:127.0.0.1" \
  -startdate "2020/01/01 00:00:00" -validity 10950
```
