package com.hrmworkforce.backend.modules.project.service;

import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.Person;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

// Tìm người để thêm vào đội, dự án. PM có thể chỉ là Employee nên không dùng được API danh sách nhân viên.
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ProjectDirectoryService {

    private final ProjectPeople people;

    public List<Person> search(String keyword) {
        return people.search(keyword);
    }
}
