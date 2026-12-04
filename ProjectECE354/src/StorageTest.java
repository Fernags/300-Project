import java.io.IOException;
import java.nio.file.*;
import java.time.LocalDate;
import java.util.*;

public class StorageTest {
    private static int passed;
    private interface Action { void run() throws Exception; }
    private static void check(boolean ok, String name) {
        if (!ok) throw new AssertionError(name);
        passed++;
        System.out.println("PASS: " + name);
    }
    private static void rejects(Class<? extends Exception> type, Action action, String name) throws Exception {
        try { action.run(); }
        catch (Exception ex) {
            if (!type.isInstance(ex)) throw ex;
            check(true, name);
            return;
        }
        throw new AssertionError("Expected rejection: " + name);
    }
    public static void main(String[] args) throws Exception {
        Path dir = Files.createTempDirectory("quiz-storage-test-");
        try {
            AccountStorage accounts = new AccountStorage(dir.resolve("accounts.properties"));
            User student = accounts.signUp("StudentTest", "example-test-password".toCharArray(), "student", null);
            check(accounts.logIn("studenttest", "example-test-password".toCharArray()).getUserId().equals(student.getUserId()), "login and username case");
            check(accounts.logIn("studenttest", "wrong-password".toCharArray()) == null, "wrong password denied");
            rejects(IllegalArgumentException.class, () -> accounts.signUp("STUDENTTEST", "another-password".toCharArray(), "student", null), "duplicate username denied");
            rejects(IllegalArgumentException.class, () -> accounts.signUp("shortpass", "short".toCharArray(), "student", null), "short password denied");
            check(new AccountStorage(dir.resolve("accounts.properties")).logIn("studenttest", "example-test-password".toCharArray()) != null, "account survives reload");
            User teacher = new User("teacher-test", "Teacher", "teacher");
            User other = new User("other-test", "Other", "student");
            Quiz quiz = new Quiz("Round trip", teacher);
            quiz.addQuestion(new Question("Choose A", new String[]{"A", "B"}, 1));
            quiz.setReviewEnabled(teacher, true);
            LocalDate due = LocalDate.of(2026, 12, 3);
            Course course = new Course("Testing", "TEST-123", teacher.getUserId(), List.of(quiz), Set.of(student.getUserId())).withDueDate(quiz, due);
            check(course.hasStudent(student) && !course.hasStudent(other), "course membership isolation");
            check(course.isOpen(quiz, due.minusDays(1)) && course.isOpen(quiz, due), "quiz open before and on due date");
            check(!course.isOpen(quiz, due.plusDays(1)), "quiz closed after due date");
            check(course.withDueDate(quiz, null).isOpen(quiz, due.plusDays(1)), "clearing due date reopens quiz");
            check(!course.withStudents(Set.of()).hasStudent(student) && course.hasStudent(student), "leaving course produces independent updated membership");
            Path file = dir.resolve("quizzes.dat");
            QuizStorage storage = new QuizStorage(file);
            check(storage.loadLibrary().quizzes().isEmpty(), "missing storage starts empty");
            Folder folder = new Folder("Results", student);
            QuizGrader grader = new QuizGrader();
            QuizResult first = grader.grade(quiz, student, List.of(1));
            Map<String, Set<Quiz>> kept = Map.of(student.getUserId(), Set.of(quiz));
            storage.saveLibrary(List.of(quiz), kept, List.of(), List.of(course));
            check(folder.getResults(student).isEmpty() && storage.loadLibrary().results().isEmpty(), "grading alone does not save attempt");
            storage.saveAttempt(List.of(quiz), kept, List.of(), List.of(course), folder, student, first);
            QuizStorage.Library loaded = new QuizStorage(file).loadLibrary();
            check(loaded.results().size() == 1 && loaded.results().get(0).getScore() == 1, "explicit save survives restart");
            check(loaded.quizzes().get(0).isReviewEnabled() && loaded.quizzes().get(0).getQuestionCount() == 1, "quiz and review settings survive restart");
            check(loaded.keptQuizzes().get(student.getUserId()).contains(loaded.quizzes().get(0)), "saved quiz references restored");
            check(loaded.courses().get(0).hasStudent(student) && due.equals(loaded.courses().get(0).getDueDate(loaded.quizzes().get(0))), "course membership and due date survive restart");
            QuizResult retry = grader.grade(quiz, student, List.of(2));
            check(folder.getResults(student).get(0) == first && storage.loadLibrary().results().get(0).getScore() == 1, "unsaved retry preserves previous result");
            storage.saveAttempt(List.of(quiz), kept, folder.getResults(student), List.of(course), folder, student, retry);
            check(folder.getResults(student).size() == 1 && storage.loadLibrary().results().size() == 1 && storage.loadLibrary().results().get(0).getScore() == 0, "saved retry replaces prior attempt");
            rejects(IllegalArgumentException.class, () -> storage.saveAttempt(List.of(quiz), kept, folder.getResults(student), List.of(course), folder, other, retry), "other student cannot save result");
            rejects(IllegalArgumentException.class, () -> storage.saveAttempt(List.of(quiz), kept, List.of(), List.of(course), new Folder("Wrong", other), student, retry), "wrong folder rejected before persistence");
            byte[] original = Files.readAllBytes(file);
            Path blocked = dir.resolve("blocked");
            Files.writeString(blocked, "not a directory");
            QuizStorage failing = new QuizStorage(blocked.resolve("quizzes.dat"));
            rejects(IOException.class, () -> failing.saveAttempt(List.of(quiz), kept, folder.getResults(student), List.of(course), folder, student, first), "disk failure reported");
            check(folder.getResults(student).get(0) == retry && Arrays.equals(original, Files.readAllBytes(file)), "failed save preserves memory and existing data");
            String[] hundred = new String[100];
            Arrays.fill(hundred, "Choice");
            Quiz boundary = new Quiz("100 choices", teacher);
            boundary.addQuestion(new Question("Boundary", hundred, 100));
            QuizStorage limitStore = new QuizStorage(dir.resolve("limit.dat"));
            limitStore.saveQuizzes(List.of(boundary));
            check(limitStore.loadQuizzes().get(0).getQuestions().get(0).getChoices().length == 100, "100 choices save and reload");
            byte[] before = Files.readAllBytes(dir.resolve("limit.dat"));
            String[] tooMany = new String[101];
            Arrays.fill(tooMany, "Choice");
            Quiz invalid = new Quiz("101 choices", teacher);
            invalid.addQuestion(new Question("Too many", tooMany, 1));
            rejects(IOException.class, () -> limitStore.saveQuizzes(List.of(invalid)), "101 choices rejected on save");
            check(Arrays.equals(before, Files.readAllBytes(dir.resolve("limit.dat"))), "invalid save preserves readable file");
            Path corrupt = dir.resolve("corrupt.dat");
            Files.write(corrupt, new byte[]{0, 0});
            rejects(IOException.class, () -> new QuizStorage(corrupt).loadLibrary(), "truncated storage rejected");
            storage.saveLibrary(List.of(), Map.of(), folder.getResults(student), List.of());
            check(storage.loadLibrary().quizzes().isEmpty() && storage.loadLibrary().results().get(0).getScore() == 0, "deleted quiz retains historical score after reload");
            System.out.println("All " + passed + " storage/account/course checks passed.");
        } finally {
            try (var paths = Files.walk(dir)) {
                for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(path);
            }
        }
    }
}
