package com.example.tuitionapp

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.room.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.*

@Entity(tableName = "students")
data class Student(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val phone: String,
    val batch: String,
    val monthlyFee: Int,
    val admissionDate: Long = System.currentTimeMillis()
)

@Entity(tableName = "attendance")
data class Attendance(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val studentId: Long,
    val date: Long,
    val present: Boolean
)

@Entity(tableName = "payments")
data class Payment(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val studentId: Long,
    val amount: Int,
    val date: Long = System.currentTimeMillis()
)

@Entity(tableName = "exams")
data class Exam(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val date: Long = System.currentTimeMillis()
)

@Entity(tableName = "marks")
data class Mark(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val examId: Long,
    val studentId: Long,
    val score: Int
)

@Dao
interface AppDao {
    @Query("SELECT * FROM students ORDER BY name") fun students(): Flow<List<Student>>
    @Insert suspend fun addStudent(s: Student): Long
    @Delete suspend fun deleteStudent(s: Student)

    @Query("SELECT * FROM attendance WHERE date = :date") fun attendanceOn(date: Long): Flow<List<Attendance>>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertAttendance(a: Attendance)

    @Query("SELECT * FROM payments ORDER BY date DESC") fun allPayments(): Flow<List<Payment>>
    @Query("SELECT COALESCE(SUM(amount),0) FROM payments WHERE studentId = :id") fun totalPaid(id: Long): Flow<Int>
    @Insert suspend fun addPayment(p: Payment)

    @Query("SELECT * FROM exams ORDER BY date DESC") fun exams(): Flow<List<Exam>>
    @Insert suspend fun addExam(e: Exam): Long

    @Query("SELECT * FROM marks WHERE examId = :examId") fun marksFor(examId: Long): Flow<List<Mark>>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertMark(m: Mark)
}

@Database(
    entities = [Student::class, Attendance::class, Payment::class, Exam::class, Mark::class],
    version = 1, exportSchema = false
)
abstract class AppDb : RoomDatabase() {
    abstract fun dao(): AppDao
    companion object {
        @Volatile private var I: AppDb? = null
        fun get(c: android.content.Context): AppDb =
            I ?: synchronized(this) {
                I ?: Room.databaseBuilder(c.applicationContext, AppDb::class.java, "tuition.db")
                    .build().also { I = it }
            }
    }
}

class VM(app: android.app.Application) : AndroidViewModel(app) {
    private val dao = AppDb.get(app).dao()
    val students = dao.students().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val payments = dao.allPayments().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val exams = dao.exams().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val todayAttendance = dao.attendanceOn(startOfDay())
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun addStudent(name: String, phone: String, batch: String, fee: Int) = viewModelScope.launch {
        dao.addStudent(Student(name = name, phone = phone, batch = batch, monthlyFee = fee))
    }
    fun deleteStudent(s: Student) = viewModelScope.launch { dao.deleteStudent(s) }
    fun markAttendance(studentId: Long, present: Boolean) = viewModelScope.launch {
        dao.upsertAttendance(Attendance(studentId = studentId, date = startOfDay(), present = present))
    }
    fun addPayment(studentId: Long, amount: Int) = viewModelScope.launch {
        dao.addPayment(Payment(studentId = studentId, amount = amount))
    }
    fun addExam(name: String) = viewModelScope.launch { dao.addExam(Exam(name = name)) }
    fun setMark(examId: Long, studentId: Long, score: Int) = viewModelScope.launch {
        dao.upsertMark(Mark(examId = examId, studentId = studentId, score = score))
    }

    fun monthsBetween(from: Long, to: Long): Int {
        val c1 = Calendar.getInstance().apply { timeInMillis = from }
        val c2 = Calendar.getInstance().apply { timeInMillis = to }
        return (c2.get(Calendar.YEAR) - c1.get(Calendar.YEAR)) * 12 +
                (c2.get(Calendar.MONTH) - c1.get(Calendar.MONTH)) + 1
    }

    companion object {
        fun startOfDay(): Long = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MaterialTheme { App() } }
    }
}

@Composable
fun App(vm: VM = viewModel()) {
    var tab by remember { mutableStateOf(0) }
    Scaffold(
        bottomBar = {
            NavigationBar {
                NavigationBarItem(tab == 0, { tab = 0 }, { Icon(Icons.Default.Person, null) }, label = { Text("Students") })
                NavigationBarItem(tab == 1, { tab = 1 }, { Icon(Icons.Default.Check, null) }, label = { Text("Attendance") })
                NavigationBarItem(tab == 2, { tab = 2 }, { Icon(Icons.Default.AttachMoney, null) }, label = { Text("Fees") })
                NavigationBarItem(tab == 3, { tab = 3 }, { Icon(Icons.Default.Edit, null) }, label = { Text("Exams") })
            }
        }
    ) { pad ->
        Box(Modifier.padding(pad)) {
            when (tab) {
                0 -> StudentsTab(vm)
                1 -> AttendanceTab(vm)
                2 -> FeesTab(vm)
                3 -> ExamsTab(vm)
            }
        }
    }
}

@Composable
fun StudentsTab(vm: VM) {
    val students by vm.students.collectAsStateWithLifecycle()
    var show by remember { mutableStateOf(false) }
    Scaffold(floatingActionButton = {
        FloatingActionButton(onClick = { show = true }) { Icon(Icons.Default.Add, null) }
    }) { p ->
        LazyColumn(Modifier.padding(p).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(students, key = { it.id }) { s ->
                Card(Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(s.name, style = MaterialTheme.typography.titleMedium)
                            Text("${s.batch} • Rs ${s.monthlyFee} • ${s.phone}", style = MaterialTheme.typography.bodySmall)
                        }
                        IconButton(onClick = { vm.deleteStudent(s) }) { Icon(Icons.Default.Delete, null) }
                    }
                }
            }
        }
    }
    if (show) {
        var n by remember { mutableStateOf("") }
        var ph by remember { mutableStateOf("") }
        var b by remember { mutableStateOf("") }
        var f by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { show = false },
            title = { Text("Add Student") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(n, { n = it }, label = { Text("Name") })
                    OutlinedTextField(ph, { ph = it }, label = { Text("Phone") })
                    OutlinedTextField(b, { b = it }, label = { Text("Batch") })
                    OutlinedTextField(f, { f = it }, label = { Text("Monthly Fee") })
                }
            },
            confirmButton = {
                TextButton(onClick = { if (n.isNotBlank()) { vm.addStudent(n, ph, b, f.toIntOrNull() ?: 0); show = false } }) { Text("Add") }
            },
            dismissButton = { TextButton(onClick = { show = false }) { Text("Cancel") } }
        )
    }
}

@Composable
fun AttendanceTab(vm: VM) {
    val students by vm.students.collectAsStateWithLifecycle()
    val att by vm.todayAttendance.collectAsStateWithLifecycle()
    val fmt = remember { SimpleDateFormat("dd MMM yyyy", Locale.getDefault()) }
    Column(Modifier.padding(16.dp)) {
        Text("Today: ${fmt.format(Date())}", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(12.dp))
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(students, key = { it.id }) { s ->
                val rec = att.firstOrNull { it.studentId == s.id }
                Card(Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(s.name, Modifier.weight(1f))
                        FilterChip(rec?.present == true, { vm.markAttendance(s.id, true) }, { Text("P") })
                        Spacer(Modifier.width(8.dp))
                        FilterChip(rec?.present == false, { vm.markAttendance(s.id, false) }, { Text("A") })
                    }
                }
            }
        }
    }
}

@Composable
fun FeesTab(vm: VM) {
    val students by vm.students.collectAsStateWithLifecycle()
    val payments by vm.payments.collectAsStateWithLifecycle()
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val totalRevenue = payments.sumOf { it.amount }
    Column(Modifier.padding(16.dp)) {
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Text("Total Collected", style = MaterialTheme.typography.bodySmall)
                Text("Rs $totalRevenue", style = MaterialTheme.typography.headlineMedium)
            }
        }
        Spacer(Modifier.height(16.dp))
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(students, key = { it.id }) { s ->
                val paid by remember(s.id) { AppDb.get(ctx).dao().totalPaid(s.id) }.collectAsStateWithLifecycle(initialValue = 0)
                val months = vm.monthsBetween(s.admissionDate, System.currentTimeMillis())
                val due = maxOf(0, months * s.monthlyFee - paid)
                Card(Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(s.name, style = MaterialTheme.typography.titleMedium)
                            Text("Paid Rs $paid • Due Rs $due", style = MaterialTheme.typography.bodySmall)
                        }
                        Button(onClick = { vm.addPayment(s.id, s.monthlyFee) }) { Text("Pay") }
                    }
                }
            }
        }
    }
}

@Composable
fun ExamsTab(vm: VM) {
    val exams by vm.exams.collectAsStateWithLifecycle()
    val students by vm.students.collectAsStateWithLifecycle()
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var showAdd by remember { mutableStateOf(false) }
    var activeExam by remember { mutableStateOf<Exam?>(null) }

    Scaffold(floatingActionButton = {
        FloatingActionButton(onClick = { showAdd = true }) { Icon(Icons.Default.Add, null) }
    }) { p ->
        LazyColumn(Modifier.padding(p).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(exams, key = { it.id }) { e ->
                Card(Modifier.fillMaxWidth(), onClick = { activeExam = e }) {
                    Column(Modifier.padding(12.dp)) {
                        Text(e.name, style = MaterialTheme.typography.titleMedium)
                        Text(SimpleDateFormat("dd MMM yyyy", Locale.getDefault()).format(Date(e.date)), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
    if (showAdd) {
        var n by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAdd = false },
            title = { Text("Add Exam") },
            text = { OutlinedTextField(n, { n = it }, label = { Text("Exam name") }) },
            confirmButton = { TextButton(onClick = { if (n.isNotBlank()) { vm.addExam(n); showAdd = false } }) { Text("Add") } },
            dismissButton = { TextButton(onClick = { showAdd = false }) { Text("Cancel") } }
        )
    }
    activeExam?.let { exam ->
        val marks by remember(exam.id) { AppDb.get(ctx).dao().marksFor(exam.id) }.collectAsStateWithLifecycle(initialValue = emptyList())
        AlertDialog(
            onDismissRequest = { activeExam = null },
            title = { Text(exam.name) },
            text = {
                LazyColumn {
                    items(students, key = { it.id }) { s ->
                        val m = marks.firstOrNull { it.studentId == s.id }
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(4.dp)) {
                            Text(s.name, Modifier.weight(1f))
                            var txt by remember(s.id, m?.score) { mutableStateOf(m?.score?.toString() ?: "") }
                            OutlinedTextField(
                                txt,
                                { txt = it.filter(Char::isDigit); txt.toIntOrNull()?.let { sc -> vm.setMark(exam.id, s.id, sc) } },
                                Modifier.width(80.dp),
                                label = { Text("Score") },
                                singleLine = true
                            )
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { activeExam = null }) { Text("Done") } }
        )
    }
}
