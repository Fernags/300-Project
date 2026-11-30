import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Map;
import java.util.List;
import java.util.Set;

public class Course {
    private final String courseName;
    private final String code;
    private final String teacherId;
    private final List<Quiz> quizzes;
    private final Set<String> studentIds;
    private final Map<Quiz, LocalDate> dueDates;

    public Course(String courseName) {
        this(courseName, "", "", List.of(), Set.of());
    }

    public Course(String courseName, String code, String teacherId,
                  List<Quiz> quizzes, Set<String> studentIds) {
        this(courseName, code, teacherId, quizzes, studentIds, Map.of());
    }

    public Course(String courseName, String code, String teacherId, List<Quiz> quizzes,
                  Set<String> studentIds, Map<Quiz, LocalDate> dueDates) {
        this.courseName = courseName;
        this.code = code;
        this.teacherId = teacherId;
        this.quizzes = new ArrayList<>(quizzes);
        this.studentIds = Set.copyOf(studentIds);
        this.dueDates = Map.copyOf(dueDates);
    }

    public void addQuiz(Quiz quiz) {
        quizzes.add(quiz);
    }

    public String getCourseName() { return courseName; }
    public String getCode() { return code; }
    public String getTeacherId() { return teacherId; }
    public Set<String> getStudentIds() { return studentIds; }
    public List<Quiz> getQuizzes() { return new ArrayList<>(quizzes); }

    public LocalDate getDueDate(Quiz quiz) { return dueDates.get(quiz); }

    public boolean isOpen(Quiz quiz, LocalDate today) {
        LocalDate due = getDueDate(quiz);
        return quizzes.contains(quiz) && (due == null || !today.isAfter(due));
    }

    public Course withStudents(Set<String> students) {
        return new Course(courseName, code, teacherId, quizzes, students, dueDates);
    }

    public Course withDueDate(Quiz quiz, LocalDate date) {
        Map<Quiz, LocalDate> updated = new java.util.HashMap<>(dueDates);
        if (date == null) updated.remove(quiz);
        else updated.put(quiz, date);
        return new Course(courseName, code, teacherId, quizzes, studentIds, updated);
    }

    public Course withQuizzes(List<Quiz> assigned) {
        Map<Quiz, LocalDate> retained = new java.util.HashMap<>(dueDates);
        retained.keySet().retainAll(assigned);
        return new Course(courseName, code, teacherId, assigned, studentIds, retained);
    }

    public boolean isOwnedBy(User user) {
        return "teacher".equals(user.getRole()) && teacherId.equals(user.getUserId());
    }

    public boolean hasStudent(User user) {
        return "student".equals(user.getRole()) && studentIds.contains(user.getUserId());
    }
}
