package com.edgemon.edgemon.device;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

public final class ApiKeyHasher {

    private static final HexFormat HEX = HexFormat.of(); // 바이트 배열 ⭤ hex 문자열

    private ApiKeyHasher() {}

    // 저장용 문자열 만들기
    public static String hash(String rawKey) {
        return HEX.formatHex(digest(rawKey)); // 32바이트를 사람이 읽고 DB에 넣을 수 있는 소문자 hex 64자로 변경
    }

    // 인증할 때 비교
    public static boolean matches(String rawKey, String storedHash) {
        byte[] digest = digest(rawKey);             // 요청으로 온 키 ⭢ 32바이트
        byte[] expected = HEX.parseHex(storedHash); // DB의 hex 64자 ⭢ 32바이트

        return MessageDigest.isEqual(digest, expected); // 상수 시간 비교
    }

    private static byte[] digest(String rawKey) {
        try {
            MessageDigest sha256 = MessageDigest.getInstance("SHA-256"); // 해시 계산기

            // rawKey.getBytes(UTF-8), 해시 함수는 문자열이 아니라 바이트를 입력으로 받음
            // digest(), 바이트를 넣으면 SHA-256 결과인 32바이트로 리턴
            return sha256.digest(rawKey.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }
}
