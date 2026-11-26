const express = require("express");
const admin = require("firebase-admin");

const app = express();
app.use(express.json());

const PORT = process.env.PORT || 3000;

// Firebase Admin SDK 초기화
const serviceAccount = JSON.parse(
  process.env.FIREBASE_SERVICE_ACCOUNT_JSON
);

admin.initializeApp({
  credential: admin.credential.cert(serviceAccount)
});

// 기본 서버 확인
app.get("/", (req, res) => {
  res.send("CareMate Email Server is running!");
});

// 이메일 인증 요청
app.post("/send-verification", async (req, res) => {
  try {
    const authHeader = req.headers.authorization;

    if (!authHeader || !authHeader.startsWith("Bearer ")) {
      return res.status(401).json({
        success: false,
        message: "인증 토큰이 필요합니다."
      });
    }

    const idToken = authHeader.substring(7);
    const decodedToken = await admin.auth().verifyIdToken(idToken);

    const user = await admin.auth().getUser(decodedToken.uid);

    if (!user.email || user.emailVerified) {
      return res.status(400).json({
        success: false,
        message: "인증이 필요한 이메일 계정이 아닙니다."
      });
    }

    const appsScriptUrl = process.env.APPS_SCRIPT_URL;
    const apiSecret = process.env.APPS_SCRIPT_SECRET;

    if (!appsScriptUrl || !apiSecret) {
      throw new Error("이메일 서버 환경 변수가 설정되지 않았습니다.");
    }

    const verificationLink =
      await admin.auth().generateEmailVerificationLink(user.email);

    const response = await fetch(appsScriptUrl, {
      method: "POST",
      headers: {
        "Content-Type": "application/json"
      },
      body: JSON.stringify({
        secret: apiSecret,
        email: user.email,
        verificationLink: verificationLink
      })
    });

    if (!response.ok) {
      throw new Error("이메일 발송 서비스 요청에 실패했습니다.");
    }

    const result = await response.json();

    if (!result.success) {
      throw new Error("이메일 발송에 실패했습니다.");
    }

    return res.json({
      success: true,
      message: "인증 이메일을 발송했습니다."
    });

  } catch (error) {
    console.error("Verification error:", error);

    return res.status(500).json({
      success: false,
      message: "인증 이메일 발송 중 오류가 발생했습니다."
    });
  }
});

app.listen(PORT, "0.0.0.0", () => {
  console.log(`CareMate Email Server listening on ${PORT}`);
});
