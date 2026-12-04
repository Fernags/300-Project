import java.io.*;
import java.time.LocalDate;
import java.time.DateTimeException;
import java.nio.file.*;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class QuizStorage {
    public static final int MAX_CHOICES = 100;
    private static final int SAVED_LIST_MARKER = 1;

    public record Library(List<Quiz> quizzes, Map<String, Set<Quiz>> keptQuizzes, List<QuizResult> results, List<Course> courses) {}

    private final Path file;

    public QuizStorage() {
        this(Path.of(System.getProperty("user.home"), ".quiz-assistant", "quizzes.dat"));
    }

    public QuizStorage(Path file) {
        this.file = file.toAbsolutePath();
    }

    public void saveQuizzes(List<Quiz> quizzes) throws IOException {
        saveLibrary(quizzes, Map.of());
    }

    public void saveLibrary(List<Quiz> quizzes, Map<String, Set<Quiz>> kept) throws IOException {
        saveLibrary(quizzes, kept, List.of());
    }

    public void saveLibrary(List<Quiz> quizzes, Map<String, Set<Quiz>> kept,
                            List<QuizResult> results) throws IOException {
        saveLibrary(quizzes, kept, results, List.of());
    }

    public void saveLibrary(List<Quiz> quizzes, Map<String, Set<Quiz>> kept,
                            List<QuizResult> results, List<Course> courses) throws IOException {
        Files.createDirectories(file.getParent());
        Path temp = Files.createTempFile(file.getParent(), "quizzes-", ".tmp");

        try {
            try (DataOutputStream out = new DataOutputStream(Files.newOutputStream(temp))) {
                out.writeInt(quizzes.size());

                for (Quiz quiz : quizzes) {
                    writeQuiz(out, quiz);
                }
                writeKeptQuizzes(out, quizzes, kept, !results.isEmpty() || !courses.isEmpty());
                writeResults(out, quizzes, results, !courses.isEmpty());
                writeCourses(out, quizzes, courses);
            }

            try {
                Files.move(temp, file,
                        StandardCopyOption.REPLACE_EXISTING,
                        StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    // Saving a submitted attempt is explicit; update memory only after disk succeeds.
    public void saveAttempt(List<Quiz> quizzes, Map<String, Set<Quiz>> kept,
                            List<QuizResult> existing, List<Course> courses,
                            Folder folder, User actor, QuizResult result) throws IOException {
        if (actor == null || result == null || !"student".equals(actor.getRole())
                || !actor.getUserId().equals(result.getStudent().getUserId())
                || !folder.isOwnedBy(actor))
            throw new IllegalArgumentException("This attempt cannot be saved by this user.");
        List<QuizResult> updated = new ArrayList<>(existing);
        updated.removeIf(previous -> previous.getQuiz() == result.getQuiz()
                && previous.getStudent().getUserId().equals(actor.getUserId()));
        updated.add(result);
        saveLibrary(quizzes, kept, updated, courses);
        folder.saveResult(result);
    }

    public List<Quiz> loadQuizzes() throws IOException {
        return loadLibrary().quizzes();
    }

    public Library loadLibrary() throws IOException {
        List<Quiz> quizzes = new ArrayList<>();
        if (Files.notExists(file)) {
            return new Library(quizzes, Map.of(), List.of(), List.of());
        }

        try (DataInputStream in = new DataInputStream(Files.newInputStream(file))) {
            int quizCount = readCount(in, 10000);
            for (int i = 0; i < quizCount; i++) {
                quizzes.add(readQuiz(in));
            }
            Map<String, Set<Quiz>> kept = readKeptQuizzes(in, quizzes);
            List<QuizResult> results = readResults(in, quizzes);
            return new Library(quizzes, kept, results, readCourses(in, quizzes));
        } catch (IllegalArgumentException e) {
            throw new IOException("Invalid quiz data.", e);
        }
    }

    // Older files end immediately after the last quiz.
    private Map<String, Set<Quiz>> readKeptQuizzes(DataInputStream in, List<Quiz> quizzes) throws IOException {
        int marker = in.read();
        if (marker == -1) return Map.of();
        if (marker != SAVED_LIST_MARKER) throw new IOException("Invalid saved quiz lists.");

        Map<String, Set<Quiz>> kept = new HashMap<>();
        int studentCount = readCount(in, 10000);
        for (int i = 0; i < studentCount; i++) {
            String studentId = in.readUTF();
            Set<Quiz> studentList = new HashSet<>();
            int quizCount = readCount(in, quizzes.size());

            for (int j = 0; j < quizCount; j++) {
                int index = in.readInt();
                if (index < 0 || index >= quizzes.size()) {
                    throw new IOException("Invalid quiz reference in a student's saved list.");
                }
                studentList.add(quizzes.get(index));
            }
            kept.put(studentId, studentList);
        }
        return kept;
    }

    private void writeKeptQuizzes(DataOutputStream out, List<Quiz> quizzes,
                                  Map<String, Set<Quiz>> kept, boolean hasResults) throws IOException {
        if (kept.isEmpty() && !hasResults) return;

        Map<Quiz, Integer> positions = new IdentityHashMap<>();
        for (int i = 0; i < quizzes.size(); i++) {
            positions.put(quizzes.get(i), i);
        }

        out.writeByte(SAVED_LIST_MARKER);
        out.writeInt(kept.size());
        for (var entry : kept.entrySet()) {
            out.writeUTF(entry.getKey());
            out.writeInt(entry.getValue().size());
            for (Quiz quiz : entry.getValue()) {
                Integer index = positions.get(quiz);
                if (index == null) throw new IOException("A saved quiz was missing from the library.");
                out.writeInt(index);
            }
        }
    }

    private void writeQuiz(DataOutputStream out, Quiz quiz) throws IOException {
        out.writeUTF(quiz.getTitle());

        writeUser(out, quiz.getCreator());

        out.writeBoolean(quiz.isReviewEnabled());
        out.writeInt(quiz.getQuestionCount());

        for (Question question : quiz.getQuestions()) {
            out.writeUTF(question.getQuestionText());

            String[] choices = question.getChoices();
            if (choices.length > MAX_CHOICES)
                throw new IOException("A question cannot have more than " + MAX_CHOICES + " choices.");
            out.writeInt(choices.length);
            for (String choice : choices) {
                out.writeUTF(choice);
            }

            out.writeInt(question.getCorrectAnswer());
        }
    }

    private Quiz readQuiz(DataInputStream in) throws IOException {
        String title = in.readUTF();
        User creator = new User(in.readUTF(), in.readUTF(), in.readUTF());
        Quiz quiz = new Quiz(title, creator);

        if (in.readBoolean()) {
            quiz.setReviewEnabled(creator, true);
        }

        int questionCount = readCount(in, 10000);
        for (int j = 0; j < questionCount; j++) {
            String text = in.readUTF();
            int choiceCount = readCount(in, MAX_CHOICES);
            String[] choices = new String[choiceCount];

            for (int k = 0; k < choiceCount; k++) {
                choices[k] = in.readUTF();
            }

            int correctAnswer = in.readInt();
            if (correctAnswer < 1 || correctAnswer > choiceCount) {
                throw new IOException("Invalid answer key.");
            }

            quiz.addQuestion(new Question(text, choices, correctAnswer));
        }
        return quiz;
    }

    // Results follow saved quiz lists. A deleted quiz is stored with its result for review.
    private void writeResults(DataOutputStream out, List<Quiz> quizzes,
                              List<QuizResult> results, boolean hasCourses) throws IOException {
        if (results.isEmpty() && !hasCourses) return;
        out.writeByte(1);
        out.writeInt(results.size());
        for (QuizResult result : results) {
            int index = quizzes.indexOf(result.getQuiz());
            out.writeInt(index);
            if (index == -1) writeQuiz(out, result.getQuiz());
            writeUser(out, result.getStudent());
            out.writeInt(result.getSubmittedAnswers().size());
            for (int answer : result.getSubmittedAnswers()) out.writeInt(answer);
        }
    }

    private List<QuizResult> readResults(DataInputStream in, List<Quiz> quizzes) throws IOException {
        int marker = in.read();
        if (marker == -1) return List.of();
        if (marker != 1) throw new IOException("Invalid saved results.");

        int count = readCount(in, 100000);
        List<QuizResult> results = new ArrayList<>();
        QuizGrader grader = new QuizGrader();
        for (int i = 0; i < count; i++) {
            int index = in.readInt();
            if (index < -1 || index >= quizzes.size()) {
                throw new IOException("Invalid quiz reference in a saved result.");
            }
            Quiz quiz = index == -1 ? readQuiz(in) : quizzes.get(index);
            User student = readUser(in);
            if (!quiz.canBeTakenBy(student)) {
                throw new IOException("Invalid student in a saved result.");
            }
            int answerCount = readCount(in, quiz.getQuestionCount());
            List<Integer> answers = new ArrayList<>();
            for (int j = 0; j < answerCount; j++) answers.add(in.readInt());
            results.add(grader.grade(quiz, student, answers));
        }
        return results;
    }

    private void writeUser(DataOutputStream out, User user) throws IOException {
        out.writeUTF(user.getUserId());
        out.writeUTF(user.getName());
        out.writeUTF(user.getRole());
    }

    private User readUser(DataInputStream in) throws IOException {
        return new User(in.readUTF(), in.readUTF(), in.readUTF());
    }

    private void writeCourses(DataOutputStream out, List<Quiz> quizzes, List<Course> courses)
            throws IOException {
        if (courses.isEmpty()) return;
        out.writeByte(2);
        out.writeInt(courses.size());
        for (Course course : courses) {
            out.writeUTF(course.getCourseName());
            out.writeUTF(course.getCode());
            out.writeUTF(course.getTeacherId());
            List<Quiz> assigned = course.getQuizzes();
            out.writeInt(assigned.size());
            for (Quiz quiz : assigned) {
                int index = quizzes.indexOf(quiz);
                if (index < 0) throw new IOException("A course quiz is missing from the library.");
                out.writeInt(index);
                LocalDate due = course.getDueDate(quiz);
                out.writeBoolean(due != null);
                if (due != null) out.writeLong(due.toEpochDay());
            }
            out.writeInt(course.getStudentIds().size());
            for (String id : course.getStudentIds()) out.writeUTF(id);
        }
    }

    private List<Course> readCourses(DataInputStream in, List<Quiz> quizzes) throws IOException {
        int marker = in.read();
        if (marker == -1) return List.of();
        if (marker != 1 && marker != 2) throw new IOException("Invalid saved courses.");

        List<Course> courses = new ArrayList<>();
        Set<String> codes = new HashSet<>();
        int count = readCount(in, 10000);
        for (int i = 0; i < count; i++) {
            String name = in.readUTF();
            String code = in.readUTF();
            String teacher = in.readUTF();
            if (!code.matches("[A-Z0-9-]{4,16}") || !codes.add(code)) {
                throw new IOException("Invalid or duplicate course code.");
            }
            List<Quiz> assigned = new ArrayList<>();
            Map<Quiz, LocalDate> dates = new HashMap<>();
            int quizCount = readCount(in, quizzes.size());
            for (int j = 0; j < quizCount; j++) {
                int index = in.readInt();
                if (index < 0 || index >= quizzes.size()) throw new IOException("Invalid course quiz reference.");
                Quiz quiz = quizzes.get(index);
                if (!teacher.equals(quiz.getCreator().getUserId()) || assigned.contains(quiz)) {
                    throw new IOException("Invalid course quiz assignment.");
                }
                assigned.add(quiz);
                if (marker == 2 && in.readBoolean()) {
                    try {
                        dates.put(quiz, LocalDate.ofEpochDay(in.readLong()));
                    } catch (DateTimeException ex) {
                        throw new IOException("Invalid quiz due date.", ex);
                    }
                }
            }
            Set<String> students = new HashSet<>();
            int studentCount = readCount(in, 100000);
            for (int j = 0; j < studentCount; j++) students.add(in.readUTF());
            courses.add(new Course(name, code, teacher, assigned, students, dates));
        }
        return courses;
    }

    private int readCount(DataInputStream in, int max) throws IOException {
        int count = in.readInt();
        if (count < 0 || count > max) {
            throw new IOException("Invalid saved quiz data.");
        }
        return count;
    }
}