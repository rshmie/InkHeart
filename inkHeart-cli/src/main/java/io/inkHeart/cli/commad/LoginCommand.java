package io.inkHeart.cli.commad;

import io.inkHeart.cli.service.auth.LoginResult;
import io.inkHeart.cli.service.auth.LoginService;
import io.inkHeart.cli.util.MessagePrinter;
import picocli.CommandLine;

import java.net.http.HttpClient;
import java.util.Arrays;
import java.util.Scanner;
import java.util.concurrent.Callable;

@CommandLine.Command(name = "login", description = "Log in to your InkHeart account.")
public class LoginCommand implements Callable<Integer> {

    @CommandLine.Option(names = {"-e", "--email"}, description = "Your email address")
    private String email;

    @Override
    public Integer call() {
        Scanner scanner = new Scanner(System.in);

        if (email == null) {
            MessagePrinter.prompt("Enter your email address:");
            email = scanner.nextLine().trim();
        }

        MessagePrinter.prompt("Enter your master password:");
        char[] passwordChars = RegisterCommand.readPasswordSafe(scanner);
        if (passwordChars == null) {
            MessagePrinter.error("Could not read your password.");
            return 1;
        }

        MessagePrinter.info("Initialising secure login...");

        LoginResult loginResult;
        try {
            loginResult = new LoginService(HttpClient.newHttpClient()).handleLogin(email, passwordChars);
        } catch (Exception e) {
            MessagePrinter.error("Login failed: " + e.getMessage());
            return 1;
        } finally {
            // The password is only needed to derive the keys. Clear it now.
            Arrays.fill(passwordChars, '\0');
        }
        if (!loginResult.succeeded()) {
            MessagePrinter.error(loginResult.message());
            return 1;
        }

        MessagePrinter.success("Login successful - Welcome back, " + email + "!");

        try {
            new InteractiveJournalUserSession(loginResult.jwtToken(), loginResult.accountKey()).start();
        } catch (Exception e) {
            MessagePrinter.error("Error while processing journal operation " + e.getMessage());
            return 1;
        }
        return 0;
    }
}

