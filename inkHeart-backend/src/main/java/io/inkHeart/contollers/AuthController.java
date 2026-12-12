package io.inkHeart.contollers;

import com.nimbusds.srp6.SRP6Exception;
import io.inkHeart.dto.*;
import io.inkHeart.entity.User;
import io.inkHeart.security.JwtUtil;
import io.inkHeart.service.AuthService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;
import java.util.Base64;

@RestController
@RequestMapping("/api/auth")
public class AuthController {
    private final AuthService authService;
    private final JwtUtil jwtUtil;
    public AuthController(AuthService authService, JwtUtil jwtUtil) {
        this.authService = authService;
        this.jwtUtil = jwtUtil;
    }

    @PostMapping("/register")
    public ResponseEntity<RegisterResponse> registerUser(@Valid @RequestBody RegisterSrpRequest srpRequest) {
        User user = authService.register(srpRequest);
        URI location = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{id}")
                .buildAndExpand(user.getId())
                .toUri();
        return ResponseEntity.created(location).body(new RegisterResponse(user.getId(), user.getEmail()));
    }

    /** Returns the SRP salt, the server's public value B, and the account's Argon2id salt and settings. */
    @PostMapping("/login/challenge")
    public ResponseEntity<LoginChallengeResponse> loginChallenge(@Valid @RequestBody LoginChallengeRequest challengeRequest) {
        return ResponseEntity.ok(authService.startLoginChallenge(challengeRequest.getEmail()));
    }

    @PostMapping("/login/verify")
    public ResponseEntity<FinalLoginResponse> loginVerify(@Valid @RequestBody LoginVerifyRequest loginVerifyRequest) {
        AuthService.VerifiedLogin verifiedLogin;
        try {
            verifiedLogin = authService.verifyLogin(loginVerifyRequest);
        } catch (SRP6Exception e) {
            verifiedLogin = null;
        }
        if (verifiedLogin == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(new FinalLoginResponse(null, null, "Login Failed! Please check your password", null));
        }

        // The client checks M2 to confirm this server really holds its verifier.
        // The wrapped account key is only released after a successful proof.
        String serverProofM2 = Base64.getEncoder().encodeToString(verifiedLogin.serverProofM2().toByteArray());
        String jwtToken = jwtUtil.generateToken(verifiedLogin.user().getEmail());
        return ResponseEntity.ok(new FinalLoginResponse(serverProofM2, jwtToken, "Client is authenticated successfully",
                verifiedLogin.user().getWrappedAccountKey()));
    }
}
