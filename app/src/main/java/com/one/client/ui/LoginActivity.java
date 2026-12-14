package com.one.client.ui;

import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;

import com.one.client.R;
import com.one.client.net.OneClient;

import org.json.JSONObject;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** 登录页：验证码 / 密码两种方式 */
public class LoginActivity extends AppCompatActivity {

    private final ExecutorService pool = Executors.newSingleThreadExecutor();
    private final Handler ui = new Handler(Looper.getMainLooper());

    private EditText areaView, mobileView, codeView, pwdView;
    private Button sendCodeBtn, loginCodeBtn, loginPwdBtn;
    private TextView statusView;

    private int countdown = 0;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_login);

        areaView = findViewById(R.id.area);
        mobileView = findViewById(R.id.mobile);
        codeView = findViewById(R.id.code);
        pwdView = findViewById(R.id.password);
        sendCodeBtn = findViewById(R.id.sendCode);
        loginCodeBtn = findViewById(R.id.loginCode);
        loginPwdBtn = findViewById(R.id.loginPwd);
        statusView = findViewById(R.id.status);

        sendCodeBtn.setOnClickListener(v -> doSendCode());
        loginCodeBtn.setOnClickListener(v -> doLoginCode());
        loginPwdBtn.setOnClickListener(v -> doLoginPwd());
    }

    private String area() {
        String a = areaView.getText().toString().trim();
        return TextUtils.isEmpty(a) ? "86" : a;
    }

    private void say(String msg, boolean error) {
        statusView.setText(msg);
        statusView.setTextColor(error ? 0xFFFF8888 : 0xFF88FF99);
    }

    private void doSendCode() {
        String mobile = mobileView.getText().toString().trim();
        if (mobile.length() < 5) {
            say("请输入正确的手机号", true);
            return;
        }
        if (countdown > 0) return;
        sendCodeBtn.setEnabled(false);
        say("正在发送…", false);

        pool.execute(() -> {
            try {
                JSONObject r = OneClient.get(this).sendSms(mobile, area());
                int c = r.optInt("code", -1);
                ui.post(() -> {
                    if (c == 200) {
                        say("验证码已发送", false);
                        startCountdown();
                    } else {
                        sendCodeBtn.setEnabled(true);
                        say(r.optString("message", "发送失败") + "（" + c + "）", true);
                    }
                });
            } catch (Exception e) {
                ui.post(() -> {
                    sendCodeBtn.setEnabled(true);
                    say("发送失败：" + e.getMessage(), true);
                });
            }
        });
    }

    private void startCountdown() {
        countdown = 60;
        ui.post(new Runnable() {
            @Override
            public void run() {
                if (countdown <= 0) {
                    sendCodeBtn.setEnabled(true);
                    sendCodeBtn.setText("获取验证码");
                    return;
                }
                sendCodeBtn.setText(countdown + "s");
                countdown--;
                ui.postDelayed(this, 1000);
            }
        });
    }

    private void doLoginCode() {
        String mobile = mobileView.getText().toString().trim();
        String code = codeView.getText().toString().trim();
        if (mobile.length() < 5) { say("请输入正确的手机号", true); return; }
        if (TextUtils.isEmpty(code)) { say("请输入验证码", true); return; }
        login(false, mobile, code);
    }

    private void doLoginPwd() {
        String mobile = mobileView.getText().toString().trim();
        String pwd = pwdView.getText().toString();
        if (mobile.length() < 5) { say("请输入正确的手机号", true); return; }
        if (TextUtils.isEmpty(pwd)) { say("请输入密码", true); return; }
        login(true, mobile, pwd);
    }

    private void login(boolean byPassword, String mobile, String secret) {
        loginCodeBtn.setEnabled(false);
        loginPwdBtn.setEnabled(false);
        say("登录中…", false);

        pool.execute(() -> {
            try {
                OneClient c = OneClient.get(this);
                JSONObject r = byPassword
                        ? c.loginByPassword(mobile, area(), secret)
                        : c.loginByCode(mobile, area(), secret);
                int code = r.optInt("code", -1);
                ui.post(() -> {
                    if (code == 200) {
                        say("登录成功", false);
                        ui.postDelayed(() -> {
                            setResult(RESULT_OK);
                            finish();
                        }, 700);
                    } else {
                        loginCodeBtn.setEnabled(true);
                        loginPwdBtn.setEnabled(true);
                        say(r.optString("message", "登录失败") + "（" + code + "）", true);
                    }
                });
            } catch (Exception e) {
                ui.post(() -> {
                    loginCodeBtn.setEnabled(true);
                    loginPwdBtn.setEnabled(true);
                    say("登录失败：" + e.getMessage(), true);
                });
            }
        });
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        pool.shutdownNow();
    }
}
