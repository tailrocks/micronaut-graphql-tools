package example;

import io.micronaut.graphql.tools.annotation.GraphQLInput;
import java.time.LocalDate;
import java.time.OffsetDateTime;

@GraphQLInput
public class RegistrationInput {

    private String email;
    private String displayName;
    private LocalDate birthday;
    private OffsetDateTime confirmedAt;

    public String getEmail() {
        return email;
    }

    public void setEmail(String email) {
        this.email = email;
    }

    public String getDisplayName() {
        return displayName;
    }

    public void setDisplayName(String displayName) {
        this.displayName = displayName;
    }

    public LocalDate getBirthday() {
        return birthday;
    }

    public void setBirthday(LocalDate birthday) {
        this.birthday = birthday;
    }

    public OffsetDateTime getConfirmedAt() {
        return confirmedAt;
    }

    public void setConfirmedAt(OffsetDateTime confirmedAt) {
        this.confirmedAt = confirmedAt;
    }

}
