use base64::engine::general_purpose::STANDARD as BASE64;
use base64::Engine;
use velox_provider_aviation::models::RawCaptcha;

#[test]
fn captcha_decodes_data_uri_prefix() {
    let png = [0x89_u8, 0x50, 0x4E, 0x47];
    let b64 = BASE64.encode(png);
    let c = RawCaptcha {
        key: "k1".into(),
        img: format!("data:image/png;base64,{b64}"),
    };
    assert_eq!(c.decode_png(), Ok(png.to_vec()));
}
